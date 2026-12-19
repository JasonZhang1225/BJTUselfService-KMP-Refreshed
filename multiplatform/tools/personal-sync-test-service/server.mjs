#!/usr/bin/env node
// 个人同步本地加密原型：隔离的本地测试服务（仅用于本机测试，不接生产、不接 Sites）。
//
// 只监听回环地址 127.0.0.1，只读写 --data-dir 指定的独立目录。
// 持久化内容只有密文信封与同步所需的最少元数据：
//   路由键：<accountBindingId>/<resource>
//   字段：version、envelope(formatVersion, cipherSuite, keyId, baseVersion, ciphertext)、lastWriteId
// 不保存密钥、明文业务字段、账号、日志或请求正文。
//
// 测试专用只读/注入接口（均只在本服务内，不会进入持久化文件）：
//   GET  /__test__/observed  -> 本进程见过的请求/响应 JSON（供测试检查泄漏）
//   GET  /__test__/summary   -> 计数摘要
//   POST /__test__/fault     -> 一次性故障注入（断网/失败），用于验证重试与不降级
// 另有 /api/v1/device/manual-assignments 陷阱路由：只计数、不保存任何内容，用于确认客户端不会回退明文上传。

import { createServer } from "node:http";
import { randomBytes } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, readdirSync, renameSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";

const STORE_FORMAT = 1;
const ENVELOPE_FORMAT_VERSION = 1;
const CIPHER_SUITE = "AES-256-GCM";
const RECORD_PATH = /^\/v1\/encrypted-records\/([^/]+)\/([^/]+)$/;
const BINDING_ID = /^[A-Za-z0-9_-]{8,48}$/;
const RESOURCE_NAME = /^[A-Za-z0-9._-]{1,64}$/;
const KEY_ID = /^[A-Za-z0-9_-]{8,64}$/;
const WRITE_ID = /^[A-Za-z0-9_-]{16,64}$/;
const BASE64URL = /^[A-Za-z0-9_-]+$/;
const MAX_BODY_BYTES = 4 * 1024 * 1024;
const MAX_CIPHERTEXT_CHARS = 3 * 1024 * 1024;

function usage() {
  return "用法: node server.mjs --data-dir <独立空目录> [--port 0]";
}

function parseArgs(argv) {
  const options = { host: "127.0.0.1", port: 0, dataDir: null };
  for (let index = 0; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === "--help" || arg === "-h") {
      console.log(usage());
      process.exit(0);
    }
    if (arg === "--data-dir") {
      options.dataDir = argv[++index] ?? null;
    } else if (arg === "--port") {
      const raw = argv[++index];
      const port = Number(raw);
      if (!Number.isInteger(port) || port < 0 || port > 65535) throw new Error("--port 必须是 0..65535 的整数");
      options.port = port;
    } else if (arg === "--host") {
      const host = argv[++index];
      // 测试服务只允许回环监听，防止误暴露到局域网或公网。
      if (host !== "127.0.0.1") throw new Error("--host 只允许 127.0.0.1");
      options.host = host;
    } else {
      throw new Error(`未知参数: ${arg}\n${usage()}`);
    }
  }
  if (!options.dataDir) throw new Error(`缺少 --data-dir\n${usage()}`);
  return options;
}

class HttpError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

const badRequest = (code, message) => new HttpError(400, code, message);
const conflict = (code, message) => new HttpError(409, code, message);

function requireObject(value, field) {
  if (value === null || typeof value !== "object" || Array.isArray(value)) {
    throw badRequest("bad_request", `${field} 必须是对象`);
  }
  return value;
}

function requireOnlyKeys(value, keys, field) {
  for (const key of Object.keys(value)) {
    if (!keys.includes(key)) throw badRequest("bad_request", `${field} 含未知字段`);
  }
}

function requireSafeInt(value, field, min = 0) {
  if (!Number.isSafeInteger(value) || value < min) throw badRequest("bad_request", `${field} 必须是整数`);
  return value;
}

function requireString(value, field, pattern, maxLength) {
  if (typeof value !== "string" || value.length > maxLength || !pattern.test(value)) {
    throw badRequest("bad_request", `${field} 格式无效`);
  }
  return value;
}

function validateEnvelope(value, expectedVersion) {
  const envelope = requireObject(value, "envelope");
  requireOnlyKeys(envelope, ["formatVersion", "cipherSuite", "keyId", "baseVersion", "ciphertext"], "envelope");
  if (envelope.formatVersion !== ENVELOPE_FORMAT_VERSION) {
    throw badRequest("bad_request", "envelope.formatVersion 不受支持");
  }
  if (envelope.cipherSuite !== CIPHER_SUITE) {
    throw badRequest("bad_request", "envelope.cipherSuite 不受支持");
  }
  const keyId = requireString(envelope.keyId, "envelope.keyId", KEY_ID, 64);
  const baseVersion = requireSafeInt(envelope.baseVersion, "envelope.baseVersion");
  if (baseVersion !== expectedVersion) throw badRequest("bad_request", "envelope.baseVersion 与 expectedVersion 不一致");
  if (typeof envelope.ciphertext !== "string" || envelope.ciphertext.length === 0 ||
      envelope.ciphertext.length > MAX_CIPHERTEXT_CHARS || !BASE64URL.test(envelope.ciphertext)) {
    throw badRequest("bad_request", "envelope.ciphertext 格式无效");
  }
  // 最短为 12 字节 IV + 16 字节 GCM 认证标签；不做解密，服务端没有密钥。
  const decoded = Buffer.from(envelope.ciphertext, "base64url");
  if (decoded.length < 28) throw badRequest("bad_request", "envelope.ciphertext 过短");
  return {
    formatVersion: ENVELOPE_FORMAT_VERSION,
    cipherSuite: CIPHER_SUITE,
    keyId,
    baseVersion,
    ciphertext: envelope.ciphertext,
  };
}

function validateWriteRequest(body) {
  const request = requireObject(body, "body");
  requireOnlyKeys(request, ["expectedVersion", "envelope", "writeId"], "写入请求");
  const expectedVersion = requireSafeInt(request.expectedVersion, "expectedVersion");
  const writeId = requireString(request.writeId, "writeId", WRITE_ID, 64);
  const envelope = validateEnvelope(request.envelope, expectedVersion);
  return { expectedVersion, writeId, envelope };
}

function validateFaultSpec(body) {
  const spec = requireObject(body, "fault");
  requireOnlyKeys(spec, ["dropNextWriteAfterCommit", "dropNextWriteBeforeCommit", "failNextWrite", "staleReadAfterCommit"], "fault");
  if (spec.staleReadAfterCommit !== undefined &&
      (spec.staleReadAfterCommit !== true || spec.dropNextWriteAfterCommit !== true)) {
    throw badRequest("bad_request", "staleReadAfterCommit 仅用于模拟丢回执后的首次旧读");
  }
  if (spec.dropNextWriteAfterCommit !== undefined && typeof spec.dropNextWriteAfterCommit !== "boolean") {
    throw badRequest("bad_request", "dropNextWriteAfterCommit 必须是布尔值");
  }
  if (spec.dropNextWriteBeforeCommit !== undefined && typeof spec.dropNextWriteBeforeCommit !== "boolean") {
    throw badRequest("bad_request", "dropNextWriteBeforeCommit 必须是布尔值");
  }
  if (spec.failNextWrite !== undefined && spec.failNextWrite !== null) {
    const fail = requireObject(spec.failNextWrite, "failNextWrite");
    requireOnlyKeys(fail, ["status", "code", "message"], "failNextWrite");
    if (!Number.isInteger(fail.status) || fail.status < 400 || fail.status > 599) {
      throw badRequest("bad_request", "failNextWrite.status 无效");
    }
    if (typeof fail.code !== "string" || !/^[a-z][a-z0-9_]{1,63}$/.test(fail.code)) {
      throw badRequest("bad_request", "failNextWrite.code 无效");
    }
    if (fail.message !== undefined && typeof fail.message !== "string") {
      throw badRequest("bad_request", "failNextWrite.message 无效");
    }
  }
  return spec;
}

function sameEnvelope(left, right) {
  return left.formatVersion === right.formatVersion &&
    left.cipherSuite === right.cipherSuite &&
    left.keyId === right.keyId &&
    left.baseVersion === right.baseVersion &&
    left.ciphertext === right.ciphertext;
}

function publicRecord(record) {
  return { version: record.version, envelope: record.envelope };
}

function createStore(dataDir) {
  const directory = resolve(dataDir);
  const file = join(directory, "records.json");
  if (existsSync(directory)) {
    const entries = readdirSync(directory);
    // 防止误把仓库目录、用户目录或已有 Site 数据目录当作隔离测试目录。
    if (entries.some((name) => name !== "records.json")) {
      throw new Error(`--data-dir 必须为空目录或只含上一轮本服务写入的 records.json: ${directory}`);
    }
  } else {
    mkdirSync(directory, { recursive: true, mode: 0o700 });
  }

  const state = { format: STORE_FORMAT, records: {} };
  if (existsSync(file)) {
    const parsed = JSON.parse(readFileSync(file, "utf8"));
    if (parsed?.format !== STORE_FORMAT || parsed?.records === null || typeof parsed?.records !== "object" || Array.isArray(parsed.records)) {
      throw new Error("records.json 格式无效");
    }
    state.records = parsed.records;
  }

  function persist() {
    const temporary = join(directory, `.records.${process.pid}.${randomBytes(4).toString("hex")}.tmp`);
    writeFileSync(temporary, JSON.stringify(state, null, 2), { encoding: "utf8", mode: 0o600 });
    renameSync(temporary, file);
  }
  persist();

  return { directory, file, state, persist };
}

function errorBody(code, message) {
  return { error: { code, message } };
}

const options = parseArgs(process.argv.slice(2));
const store = createStore(options.dataDir);
const observed = [];
const faults = { dropNextWriteAfterCommit: false, dropNextWriteBeforeCommit: false, failNextWrite: null };
let staleRead = null;
const counters = { plaintextTrapHits: 0, acceptedWrites: 0, writeRequests: 0 };

function remember(entry) {
  observed.push(entry);
  // 测试观察缓冲限制上限，避免长测试占用内存；不写磁盘。
  if (observed.length > 256) observed.shift();
}

function sendJson(response, status, body) {
  const text = JSON.stringify(body);
  response.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
    "content-length": Buffer.byteLength(text),
  });
  response.end(text);
  return text;
}

async function readBody(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) throw new HttpError(413, "too_large", "请求体过大");
    chunks.push(chunk);
  }
  if (size === 0) return { raw: "", parsed: null };
  const raw = Buffer.concat(chunks).toString("utf8");
  try {
    return { raw, parsed: JSON.parse(raw) };
  } catch {
    throw badRequest("bad_json", "请求不是合法 JSON");
  }
}

function routeRecord(pathname) {
  const match = RECORD_PATH.exec(pathname);
  if (!match) return null;
  const [, binding, resource] = match;
  if (!BINDING_ID.test(binding) || !RESOURCE_NAME.test(resource)) {
    throw badRequest("bad_request", "记录路由键格式无效");
  }
  return { binding, resource, key: `${binding}/${resource}` };
}

function handleRead(response, recordKey) {
  // 仅下一次同路由 GET 返回提交前的快照，PUT 始终对真实最新版本做 CAS。
  const stale = staleRead?.key === recordKey.key;
  const record = stale ? staleRead.record : store.state.records[recordKey.key];
  if (stale) staleRead = null;
  if (!record) {
    const text = sendJson(response, 404, errorBody("not_found", "加密记录不存在"));
    return { status: 404, responseBody: text };
  }
  const body = publicRecord(record);
  const text = sendJson(response, 200, body);
  return { status: 200, responseBody: text };
}

function handleWrite(request, response, recordKey, rawBody) {
  counters.writeRequests += 1;
  if (faults.dropNextWriteBeforeCommit) {
    faults.dropNextWriteBeforeCommit = false;
    request.socket.destroy();
    return { status: 0, responseBody: null, dropped: "before_commit" };
  }
  const write = validateWriteRequest(rawBody);
  if (faults.failNextWrite) {
    const failure = faults.failNextWrite;
    faults.failNextWrite = null;
    const text = sendJson(response, failure.status, errorBody(failure.code, failure.message ?? "模拟服务失败"));
    return { status: failure.status, responseBody: text };
  }

  const existing = store.state.records[recordKey.key];
  if (existing) {
    if (existing.envelope.keyId !== write.envelope.keyId) {
      // 服务端不认识密钥，但可以拒绝把已存在记录改写成另一个 keyId 的信封；同 keyId 的伪造密钥由客户端预解密拦截。
      throw conflict("personal_sync_key_mismatch", "本机密钥与加密记录不匹配");
    }
    if (existing.lastWriteId === write.writeId) {
      if (existing.version === write.expectedVersion + 1 && sameEnvelope(existing.envelope, write.envelope)) {
        // 上一次写入已提交但回执丢失：同一 writeId + 同一信封重试直接返回原记录，不新增版本、不重复创建。
        const text = sendJson(response, 200, publicRecord(existing));
        return { status: 200, responseBody: text, idempotentReplay: true };
      }
      if (existing.version > write.expectedVersion + 1) {
        throw conflict("revision_conflict", "加密记录版本已变化，请重新读取后由用户处理冲突");
      }
      throw badRequest("bad_request", "writeId 已被不同请求使用");
    }
  }
  const currentVersion = existing?.version ?? 0;
  if (currentVersion !== write.expectedVersion) {
    throw conflict("revision_conflict", "加密记录版本已变化，请重新读取后由用户处理冲突");
  }

  const stored = {
    version: currentVersion + 1,
    envelope: write.envelope,
    lastWriteId: write.writeId,
  };
  if (faults.dropNextWriteAfterCommit) {
    // 先提交并落盘，再断开连接，模拟“服务端已写入但客户端没收到回执”。
    store.state.records[recordKey.key] = stored;
    store.persist();
    counters.acceptedWrites += 1;
    if (faults.staleReadAfterCommit) staleRead = { key: recordKey.key, record: existing };
    faults.staleReadAfterCommit = false;
    faults.dropNextWriteAfterCommit = false;
    request.socket.destroy();
    return { status: 0, responseBody: null, dropped: "after_commit" };
  }
  store.state.records[recordKey.key] = stored;
  store.persist();
  counters.acceptedWrites += 1;
  const text = sendJson(response, 200, publicRecord(stored));
  return { status: 200, responseBody: text };
}

const server = createServer(async (request, response) => {
  const method = (request.method ?? "GET").toUpperCase();
  const url = new URL(request.url ?? "/", "http://127.0.0.1");
  const pathname = url.pathname;
  // 测试观察/控制接口不出现在 observed 中。
  if (pathname === "/__test__/observed" && method === "GET" && url.search === "") {
    sendJson(response, 200, { observed });
    return;
  }
  if (pathname === "/__test__/summary" && method === "GET" && url.search === "") {
    sendJson(response, 200, {
      recordCount: Object.keys(store.state.records).length,
      observedCount: observed.length,
      ...counters,
    });
    return;
  }
  if (pathname === "/__test__/fault" && method === "POST" && url.search === "") {
    try {
      const { parsed } = await readBody(request);
      const spec = validateFaultSpec(parsed);
      if (spec.dropNextWriteAfterCommit === true) {
        faults.dropNextWriteAfterCommit = true;
        faults.staleReadAfterCommit = spec.staleReadAfterCommit === true;
      }
      if (spec.dropNextWriteBeforeCommit === true) faults.dropNextWriteBeforeCommit = true;
      if (spec.failNextWrite) faults.failNextWrite = { ...spec.failNextWrite };
      sendJson(response, 200, { ok: true });
    } catch (error) {
      const status = error instanceof HttpError ? error.status : 500;
      const code = error instanceof HttpError ? error.code : "internal";
      const message = error instanceof HttpError ? error.message : "服务器内部错误";
      sendJson(response, status, errorBody(code, message));
    }
    return;
  }

  let entry = { method, path: pathname, status: 500, requestBody: null, responseBody: null };
  try {
    if (url.search !== "") throw badRequest("bad_request", "不接受查询参数");
    // 明文回退陷阱：Sites 手动作业明文接口的本地替身。只计数、不保存，任何命中都说明发生了明文回退尝试。
    if (pathname === "/api/v1/device/manual-assignments" || pathname.startsWith("/api/v1/device/")) {
      if (["POST", "PUT", "DELETE", "PATCH"].includes(method)) {
        const { raw } = await readBody(request);
        entry.requestBody = raw || null;
      }
      counters.plaintextTrapHits += 1;
      const text = sendJson(response, 200, { items: [] });
      entry.status = 200;
      entry.responseBody = text;
      remember(entry);
      return;
    }

    const recordKey = routeRecord(pathname);
    if (!recordKey) throw new HttpError(404, "not_found", "路径不存在");
    if (method === "GET") {
      const result = handleRead(response, recordKey);
      entry.status = result.status;
      entry.responseBody = result.responseBody;
    } else if (method === "PUT") {
      const { raw, parsed } = await readBody(request);
      entry.requestBody = raw || null;
      const result = handleWrite(request, response, recordKey, parsed);
      entry.status = result.status;
      entry.responseBody = result.responseBody;
    } else {
      throw new HttpError(405, "method_not_allowed", "方法不支持");
    }
  } catch (error) {
    const status = error instanceof HttpError ? error.status : 500;
    const code = error instanceof HttpError ? error.code : "internal";
    const message = error instanceof HttpError ? error.message : "服务器内部错误";
    if (!response.headersSent && !response.writableEnded) {
      const text = sendJson(response, status, errorBody(code, message));
      entry.status = status;
      entry.responseBody = text;
    } else if (entry.status === 500) {
      entry.status = status;
    }
    if (!(entry.status === 0 && error instanceof Error && error.code === "ECONNRESET")) {
      // 连接中断时 socket 可能已不可写；观察记录保留 status=0。
    }
  } finally {
    if (entry.status !== 0 || method === "PUT") remember(entry);
  }
});

server.on("error", (error) => {
  console.error(`ERROR ${error.message}`);
  process.exit(1);
});

server.listen(options.port, options.host, () => {
  const address = server.address();
  const url = `http://${options.host}:${address.port}`;
  console.log(`READY ${JSON.stringify({ url, host: options.host, port: address.port, pid: process.pid, dataDir: store.directory })}`);
});

function shutdown() {
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(0), 1000).unref();
}
process.on("SIGTERM", shutdown);
process.on("SIGINT", shutdown);
