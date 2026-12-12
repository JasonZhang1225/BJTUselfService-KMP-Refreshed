/**
 * Security helpers: constant-time token comparison, secret redaction and
 * content-based ETags. Nothing in this module writes to logs.
 */

export function parseBearerToken(headerValue: string | null): string | null {
  if (!headerValue) return null;
  const match = /^Bearer[ \t]+(.+)$/i.exec(headerValue);
  if (!match) return null;
  const token = match[1].trim();
  return token.length > 0 ? token : null;
}

/**
 * Hashes both inputs before comparing so the comparison does not leak the
 * expected token length through an early return.
 */
export async function safeEqual(
  supplied: string,
  expected: string,
): Promise<boolean> {
  const encoder = new TextEncoder();
  const [left, right] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(supplied)),
    crypto.subtle.digest("SHA-256", encoder.encode(expected)),
  ]);
  const a = new Uint8Array(left);
  const b = new Uint8Array(right);
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) {
    diff |= a[i] ^ b[i];
  }
  return diff === 0;
}

export function redactSecrets(
  input: string,
  secrets: Array<string | undefined>,
): string {
  let output = input;
  const unique = Array.from(
    new Set(
      secrets
        .filter((item): item is string => typeof item === "string")
        .map((item) => item.trim())
        .filter((item) => item.length >= 4),
    ),
  ).sort((a, b) => b.length - a.length);

  for (const secret of unique) {
    output = output.split(secret).join("[redacted]");
  }
  return output;
}

export async function etagFor(body: string): Promise<string> {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(body),
  );
  const bytes = new Uint8Array(digest).slice(0, 16);
  const hex = Array.from(bytes, (byte) =>
    byte.toString(16).padStart(2, "0"),
  ).join("");
  return `"${hex}"`;
}

export function etagMatches(
  ifNoneMatch: string | null,
  etag: string,
): boolean {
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

export function randomHex(byteLength = 16): string {
  const bytes = new Uint8Array(byteLength);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join(
    "",
  );
}

export function nowIso(): string {
  return new Date().toISOString();
}
