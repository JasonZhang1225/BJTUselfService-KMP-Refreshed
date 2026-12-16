import {
  HttpError,
  PayloadTooLargeError,
  ValidationError,
} from "./errors.ts";

export interface JsonResponseOptions {
  status?: number;
  headers?: Record<string, string>;
  cacheControl?: string;
}

const SECURITY_HEADERS: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
  "X-Frame-Options": "DENY",
  "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
};

export function jsonResponse(
  data: unknown,
  options: JsonResponseOptions = {},
): Response {
  const headers = new Headers(SECURITY_HEADERS);
  headers.set("Content-Type", "application/json; charset=utf-8");
  headers.set("Cache-Control", options.cacheControl ?? "no-store");
  for (const [key, value] of Object.entries(options.headers ?? {})) {
    headers.set(key, value);
  }
  return new Response(JSON.stringify(data), {
    status: options.status ?? 200,
    headers,
  });
}

export function errorResponse(error: HttpError): Response {
  const body: Record<string, unknown> = {
    ok: false,
    error: error.code,
    message: error.message,
  };
  if (error.details !== undefined) {
    body.details = error.details;
  }
  return jsonResponse(body, { status: error.status });
}

export function textResponse(
  body: string,
  options: {
    status?: number;
    contentType: string;
    headers?: Record<string, string>;
    cacheControl?: string;
  },
): Response {
  const headers = new Headers(SECURITY_HEADERS);
  headers.set("Content-Type", options.contentType);
  headers.set("Cache-Control", options.cacheControl ?? "no-store");
  for (const [key, value] of Object.entries(options.headers ?? {})) {
    headers.set(key, value);
  }
  return new Response(body, {
    status: options.status ?? 200,
    headers,
  });
}

export function emptyResponse(
  status: number,
  headers: Record<string, string> = {},
): Response {
  const responseHeaders = new Headers(SECURITY_HEADERS);
  for (const [key, value] of Object.entries(headers)) {
    responseHeaders.set(key, value);
  }
  return new Response(null, { status, headers: responseHeaders });
}

export function methodNotAllowed(allowed: string): Response {
  return jsonResponse(
    {
      ok: false,
      error: "method_not_allowed",
      message: `只支持 ${allowed}`,
    },
    { status: 405, headers: { Allow: allowed } },
  );
}

export function notFound(): Response {
  return jsonResponse(
    {
      ok: false,
      error: "not_found",
      message: "接口不存在",
    },
    { status: 404 },
  );
}

/**
 * Reads a JSON object with a hard size limit. Arrays and primitives are
 * rejected so every admin endpoint can treat the body as a property bag.
 */
export async function readJsonObject(
  request: Request,
  options: { allowEmpty?: boolean; maxBytes?: number } = {},
): Promise<Record<string, unknown>> {
  const maxBytes = options.maxBytes ?? 64 * 1024;
  const contentType = request.headers.get("content-type") ?? "";
  if (!contentType.toLowerCase().includes("application/json")) {
    throw new ValidationError("Content-Type 必须是 application/json");
  }

  let text: string;
  try {
    text = await request.text();
  } catch {
    throw new ValidationError("无法读取请求体");
  }

  if (new TextEncoder().encode(text).byteLength > maxBytes) {
    throw new PayloadTooLargeError(maxBytes);
  }
  if (text.trim().length === 0) {
    if (options.allowEmpty) return {};
    throw new ValidationError("请求体不能为空");
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    throw new ValidationError("请求体不是合法 JSON");
  }
  if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
    throw new ValidationError("请求体必须是 JSON 对象");
  }
  return parsed as Record<string, unknown>;
}
