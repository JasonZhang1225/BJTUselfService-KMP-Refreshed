/**
 * Read-only public data endpoint for the test worker.
 *
 * The payload comes from a Git-tracked JSON file bundled at build time. This
 * module never reads KV/R2/D1, never calls the network, never reads request
 * headers other than conditional GET headers, and never writes logs with
 * request or account data.
 */

export const PUBLIC_DATA_PATH = "/public-data/v1.json";
export const PUBLIC_DATA_CACHE_CONTROL = "public, max-age=60, must-revalidate";

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
  "Access-Control-Allow-Headers": "If-None-Match",
  "Access-Control-Expose-Headers": "ETag, Cache-Control",
  "Access-Control-Max-Age": "600",
};

const SECURITY_HEADERS: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
  "X-Frame-Options": "DENY",
  "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
};

function normalizePath(pathname: string): string {
  const stripped = pathname.replace(/\/+$/, "");
  return stripped.length === 0 ? "/" : stripped;
}

async function strongEtagFor(body: string): Promise<string> {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(body),
  );
  const bytes = new Uint8Array(digest).slice(0, 16);
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0"))
    .join("");
  return `"${hex}"`;
}

function etagMatches(ifNoneMatch: string | null, etag: string): boolean {
  if (!ifNoneMatch) return false;
  return ifNoneMatch
    .split(",")
    .map((part) => part.trim())
    .some((part) => {
      if (part === "*") return true;
      const withoutWeak = part.startsWith("W/") ? part.slice(2) : part;
      return withoutWeak === etag;
    });
}

function baseHeaders(etag: string): Headers {
  const headers = new Headers(SECURITY_HEADERS);
  for (const [key, value] of Object.entries(CORS_HEADERS)) {
    headers.set(key, value);
  }
  headers.set("Content-Type", "application/json; charset=utf-8");
  headers.set("Content-Language", "zh-CN");
  headers.set("Cache-Control", PUBLIC_DATA_CACHE_CONTROL);
  headers.set("ETag", etag);
  return headers;
}

function jsonError(
  status: number,
  code: string,
  message: string,
  extraHeaders: Record<string, string> = {},
): Response {
  const headers = new Headers(SECURITY_HEADERS);
  headers.set("Content-Type", "application/json; charset=utf-8");
  headers.set("Cache-Control", "no-store");
  for (const [key, value] of Object.entries(extraHeaders)) {
    headers.set(key, value);
  }
  return new Response(JSON.stringify({ ok: false, error: code, message }), {
    status,
    headers,
  });
}

export async function handlePublicDataRequest(
  request: Request,
  payloadText: string,
): Promise<Response> {
  const url = new URL(request.url);
  const path = normalizePath(url.pathname);
  const method = request.method.toUpperCase();

  if (path !== PUBLIC_DATA_PATH) {
    return jsonError(404, "not_found", "接口不存在");
  }
  if (method === "OPTIONS") {
    const headers = new Headers(SECURITY_HEADERS);
    for (const [key, value] of Object.entries(CORS_HEADERS)) {
      headers.set(key, value);
    }
    headers.set("Cache-Control", "no-store");
    return new Response(null, { status: 204, headers });
  }
  if (method !== "GET" && method !== "HEAD") {
    return jsonError(405, "method_not_allowed", "只支持 GET, HEAD, OPTIONS", {
      Allow: "GET, HEAD, OPTIONS",
      ...CORS_HEADERS,
    });
  }

  const etag = await strongEtagFor(payloadText);
  const headers = baseHeaders(etag);
  if (etagMatches(request.headers.get("if-none-match"), etag)) {
    return new Response(null, { status: 304, headers });
  }
  if (method === "HEAD") {
    headers.set(
      "Content-Length",
      String(new TextEncoder().encode(payloadText).byteLength),
    );
    return new Response(null, { status: 200, headers });
  }
  return new Response(payloadText, { status: 200, headers });
}
