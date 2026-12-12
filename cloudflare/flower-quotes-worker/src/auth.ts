import { ConfigError, UnauthorizedError } from "./errors.ts";
import { parseBearerToken, safeEqual } from "./security.ts";
import { readConfig } from "./config.ts";
import type { Env } from "./types.ts";

/**
 * Admin authentication. Only the Authorization header is accepted; tokens in
 * query strings are never read (they would end up in logs and referrers).
 */
export async function requireAdmin(env: Env, request: Request): Promise<void> {
  const config = readConfig(env);
  if (!config.adminToken) {
    throw new ConfigError("尚未配置 ADMIN_TOKEN，后台接口不可用");
  }
  const supplied = parseBearerToken(request.headers.get("authorization"));
  if (!supplied) {
    throw new UnauthorizedError();
  }
  if (!(await safeEqual(supplied, config.adminToken))) {
    throw new UnauthorizedError();
  }
}
