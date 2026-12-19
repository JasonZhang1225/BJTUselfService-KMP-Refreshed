import { ProtocolError } from "./protocol.js";

const bad = () => { throw new ProtocolError(400, "invalid_vault_request", "加密同步请求格式无效"); };
const conflict = () => { throw new ProtocolError(409, "vault_conflict", "密文版本或设备授权已变化"); };
const active = "EXISTS (SELECT 1 FROM devices WHERE device_id=? AND account_binding_id=? AND scopes_revision=? AND revoked_at IS NULL)";
const encoded = /^[A-Za-z0-9_-]+$/;

function fields(body, names) {
  if (!body || typeof body !== "object" || Array.isArray(body) ||
      Object.keys(body).length !== names.length || names.some(key => !Object.hasOwn(body, key))) bad();
}
function blob(value, max) {
  if (typeof value !== "string" || value.length < 40 || value.length > max || !encoded.test(value)) bad();
}

// Device-only endpoint. No owner, dashboard, MCP or snapshot access to these tables.
export async function vaultRequest(service, device, method, body) {
  const q = service.q.bind(service);
  const args = [device.device_id, device.account_binding_id, device.scopes_revision];
  const schema = await q("SELECT value FROM template_meta WHERE key='schema_migration'").first();
  if (!(Number(schema?.value) >= 8)) throw new ProtocolError(426, "vault_upgrade", "请升级私人 Site 并执行 0008 迁移");
  if (method === "GET") {
    const row = await q(`SELECT v.version, v.ciphertext FROM devices d LEFT JOIN private_vault v ON v.id=1
      WHERE d.device_id=? AND d.account_binding_id=? AND d.scopes_revision=? AND d.revoked_at IS NULL`, ...args).first();
    if (!row) conflict();
    return row.version === null ? { version: 0, ciphertext: "" } : row;
  }
  if (method === "PUT") {
    fields(body, ["version", "ciphertext"]);
    const { version, ciphertext } = body;
    blob(ciphertext, 60000);
    if (!Number.isSafeInteger(version) || version < 0 || version >= Number.MAX_SAFE_INTEGER) bad();
    const saved = version === 0
      ? await q(`INSERT OR IGNORE INTO private_vault SELECT 1,1,? WHERE ${active} RETURNING version,ciphertext`, ciphertext, ...args).first()
      : await q(`UPDATE private_vault SET version=version+1,ciphertext=? WHERE id=1 AND version=? AND ${active}
          RETURNING version,ciphertext`, ciphertext, version, ...args).first();
    if (saved) return saved;
    // Only an identical sealed request can recover its lost receipt.
    const retry = await q(`SELECT version,ciphertext FROM private_vault WHERE version=? AND ciphertext=? AND ${active}`,
      version+1, ciphertext, ...args).first();
    return retry ?? conflict();
  }
  const now = service.now();
  if (typeof body?.ticket !== "string" || !/^[a-f0-9]{64}$/.test(body.ticket)) bad();
  await q("DELETE FROM vault_transfer WHERE expires_at<=?", now).run();
  if (body.action === "offer") {
    fields(body, ["action", "ticket", "ciphertext"]);
    blob(body.ciphertext, 256);
    const saved = await q(`INSERT INTO vault_transfer(issuer,ticket,ciphertext,expires_at)
      SELECT ?,?,?,? WHERE ${active} ON CONFLICT(issuer) DO UPDATE SET ticket=excluded.ticket,
      ciphertext=excluded.ciphertext,expires_at=excluded.expires_at RETURNING expires_at`,
      device.device_id, body.ticket, body.ciphertext, now+120, ...args).first();
    if (!saved) conflict();
    return { ok: true };
  }
  fields(body, ["action", "ticket"]);
  if (body.action === "cancel") {
    await q("DELETE FROM vault_transfer WHERE issuer=? AND ticket=?", device.device_id, body.ticket).run();
    return { ok: true };
  }
  if (body.action !== "claim") bad();
  const result = await q(`DELETE FROM vault_transfer WHERE ticket=? AND expires_at>? AND issuer<>?
    AND EXISTS (SELECT 1 FROM devices WHERE device_id=issuer AND revoked_at IS NULL) AND ${active} RETURNING ciphertext`,
    body.ticket, now, device.device_id, ...args).first();
  if (!result) throw new ProtocolError(410, "transfer_expired", "请在原设备重新生成二维码");
  return result;
}
