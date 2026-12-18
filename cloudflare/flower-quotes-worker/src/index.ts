import { handleAdminApi } from "./admin.ts";
import { renderAdminPage } from "./adminPage.ts";
import { requireAdmin } from "./auth.ts";
import { SERVICE_NAME, TIME_ZONE, readConfig } from "./config.ts";
import { HttpError, StoredDataError } from "./errors.ts";
import { runScheduled } from "./generation.ts";
import {
  emptyResponse,
  errorResponse,
  jsonResponse,
  methodNotAllowed,
  notFound,
  textResponse,
} from "./http.ts";
import { handlePublicDataRequest, PUBLIC_DATA_PATH } from "./publicData.ts";
import { beijingDate, projectToPublicV2, projectToV1 } from "./quotes.ts";
import {
  etagFor,
  etagMatches,
  nowIso,
  randomHex,
  redactSecrets,
} from "./security.ts";
import { readLatest } from "./store.ts";
import type {
  Env,
  ExecutionContextLike,
  ScheduledControllerLike,
} from "./types.ts";

const PUBLIC_LATEST = "/v1/flower-quotes.json";
const PUBLIC_LATEST_LEGACY = "/api/v1/quotes/latest";
const PUBLIC_HEALTH = "/api/v1/health";

const PUBLIC_CACHE_CONTROL = "public, max-age=60, must-revalidate";

const PUBLIC_CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
  "Access-Control-Allow-Headers": "If-None-Match, Content-Type",
  "Access-Control-Max-Age": "86400",
  "Access-Control-Expose-Headers": "ETag, Last-Modified, Cache-Control",
};

function normalizePath(pathname: string): string {
  const stripped = pathname.replace(/\/+$/, "");
  return stripped.length === 0 ? "/" : stripped;
}

function addPublicCors(response: Response): Response {
  for (const [key, value] of Object.entries(PUBLIC_CORS_HEADERS)) {
    response.headers.set(key, value);
  }
  return response;
}

async function handlePublicLatest(
  request: Request,
  env: Env,
  format: "v1" | "v2",
): Promise<Response> {
  const method = request.method.toUpperCase();
  if (method === "OPTIONS") {
    return emptyResponse(204, PUBLIC_CORS_HEADERS);
  }
  if (method !== "GET" && method !== "HEAD") {
    return addPublicCors(methodNotAllowed("GET, HEAD, OPTIONS"));
  }

  let payload;
  try {
    const latest = await readLatest(env);
    payload = latest.payload;
  } catch (error) {
    if (error instanceof StoredDataError) {
      // Public clients get a generic error; never expose stored-data details.
      return addPublicCors(
        jsonResponse(
          {
            ok: false,
            error: "quotes_unavailable",
            message: "台词池暂不可用，请稍后再试",
          },
          { status: 503, cacheControl: "no-store" },
        ),
      );
    }
    throw error;
  }

  const representation =
    format === "v1" ? projectToV1(payload) : projectToPublicV2(payload);
  const body = JSON.stringify(representation);
  // Independent strong ETags per contract representation so v1 and v2
  // conditional requests never cross-contaminate.
  const etag = await etagFor(`${format}:${payload.revision || body}`);
  const headers = new Headers({
    ...PUBLIC_CORS_HEADERS,
    "Content-Type": "application/json; charset=utf-8",
    "Content-Language": "zh-CN",
    "Cache-Control": PUBLIC_CACHE_CONTROL,
    ETag: etag,
    "Last-Modified": new Date(payload.updatedAt).toUTCString(),
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    "X-Frame-Options": "DENY",
    "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
  });

  if (etagMatches(request.headers.get("if-none-match"), etag)) {
    return new Response(null, { status: 304, headers });
  }
  if (method === "HEAD") {
    return new Response(null, { status: 200, headers });
  }
  return new Response(body, { status: 200, headers });
}

function handleHealth(env: Env): Response {
  return jsonResponse({
    ok: true,
    service: SERVICE_NAME,
    now: nowIso(),
    timezone: TIME_ZONE,
    date: beijingDate(),
  });
}

function handleRoot(): Response {
  return jsonResponse({
    ok: true,
    service: SERVICE_NAME,
    description: "全员共享每日小花台词池（只读公开接口）",
    endpoints: {
      health: PUBLIC_HEALTH,
      latest: PUBLIC_LATEST,
      latestLegacy: PUBLIC_LATEST_LEGACY,
      publicData: PUBLIC_DATA_PATH,
    },
  });
}

function handleRobots(): Response {
  return textResponse("User-agent: *\nDisallow: /admin\nDisallow: /admin/api\n", {
    contentType: "text/plain; charset=utf-8",
    cacheControl: "public, max-age=86400",
  });
}

function handleAdminPage(): Response {
  const nonce = randomHex(16);
  const csp = [
    "default-src 'none'",
    `script-src 'nonce-${nonce}'`,
    `style-src 'nonce-${nonce}'`,
    "connect-src 'self'",
    "img-src 'none'",
    "font-src 'none'",
    "base-uri 'none'",
    "form-action 'none'",
    "frame-ancestors 'none'",
  ].join("; ");
  return textResponse(renderAdminPage(nonce), {
    contentType: "text/html; charset=utf-8",
    headers: {
      "Content-Security-Policy": csp,
      "X-Robots-Tag": "noindex, nofollow",
    },
  });
}

async function handleRequest(
  request: Request,
  env: Env,
): Promise<Response> {
  const url = new URL(request.url);
  const path = normalizePath(url.pathname);
  const method = request.method.toUpperCase();

  if (path === "/") {
    if (method !== "GET" && method !== "HEAD") {
      return methodNotAllowed("GET, HEAD");
    }
    return handleRoot();
  }
  if (path === PUBLIC_HEALTH) {
    if (method !== "GET" && method !== "HEAD") {
      return methodNotAllowed("GET, HEAD");
    }
    return handleHealth(env);
  }
  if (path === PUBLIC_LATEST) {
    return handlePublicLatest(request, env, "v2");
  }
  if (path === PUBLIC_LATEST_LEGACY) {
    return handlePublicLatest(request, env, "v1");
  }
  if (path === PUBLIC_DATA_PATH) {
    return handlePublicDataRequest(request, env);
  }
  if (path === "/robots.txt") {
    if (method !== "GET" && method !== "HEAD") {
      return methodNotAllowed("GET, HEAD");
    }
    return handleRobots();
  }
  if (path === "/admin") {
    if (method !== "GET" && method !== "HEAD") {
      return methodNotAllowed("GET, HEAD");
    }
    return handleAdminPage();
  }
  if (path.startsWith("/admin/api/")) {
    await requireAdmin(env, request);
    return handleAdminApi(request, env, path);
  }

  return notFound();
}

export default {
  async fetch(
    request: Request,
    env: Env,
    _ctx: ExecutionContextLike,
  ): Promise<Response> {
    const url = new URL(request.url);
    const path = normalizePath(url.pathname);
    try {
      return await handleRequest(request, env);
    } catch (error) {
      if (error instanceof HttpError) {
        const response = errorResponse(error);
        if (error.status === 401) {
          response.headers.set("WWW-Authenticate", 'Bearer realm="admin"');
        }
        return response;
      }
      const config = readConfig(env);
      const message = redactSecrets(
        error instanceof Error ? error.message : String(error),
        [
          config.apiKey,
          config.deepseekApiKey,
          config.geminiApiKey,
          config.geminiProxyKey,
          config.adminToken,
          env.QWEATHER_API_KEY,
          env.QWEATHER_PRIVATE_KEY,
        ],
      ).slice(0, 600);
      console.error(
        JSON.stringify({
          event: "flower_quotes_worker_error",
          path,
          error: message,
        }),
      );
      return jsonResponse(
        {
          ok: false,
          error: "internal_error",
          message: "服务器内部错误",
        },
        { status: 500 },
      );
    }
  },

  async scheduled(
    controller: ScheduledControllerLike,
    env: Env,
    ctx: ExecutionContextLike,
  ): Promise<void> {
    ctx.waitUntil(runScheduled(env, controller.scheduledTime));
  },
};
