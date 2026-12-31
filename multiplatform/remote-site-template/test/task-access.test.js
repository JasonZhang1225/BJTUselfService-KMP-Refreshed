import test from "node:test";
import assert from "node:assert/strict";
import { handle } from "../src/index.js";
import { RemoteService } from "../src/core.js";
import { LIMITS } from "../src/protocol.js";
import { createSite, fixture, pairDevice, snapshotFor } from "./helpers.js";

async function setup(t, scopes = ["schedule"]) {
  const site = createSite();
  t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { scopes });
  const token = device.deviceToken;
  const enqueue = (key, args = {}, operation = "query") => site.call("POST", "/api/v1/owner/tasks", {
    owner: true, body: { operation, idempotencyKey: `scope_test_${key}`, arguments: args },
  });
  const poll = async () => (await site.call("POST", "/api/v1/device/poll", { token })).body.task;
  const submit = (task, result) => site.call("POST", `/api/v1/device/tasks/${task.requestId}/result`, {
    token, body: { leaseId: task.leaseId, status: "succeeded", result },
  });
  const read = task => site.call("GET", `/api/v1/owner/tasks/${task.requestId}`, { owner: true });
  return { site, token, device, enqueue, poll, submit, read };
}

test("即时日程对显式类别逐一验权，默认范围在领取和返回时都收窄", async t => {
  const { enqueue, poll, submit, read } = await setup(t);
  for (const kind of ["library", "exam", "assignment_due", "assignment_open", "assignment_discount"]) {
    const denied = await enqueue(kind, { command: "calendar", kinds: ["class", kind] });
    assert.equal(denied.status, 403);
    assert.equal(denied.body.error.code, "scope_denied");
  }
  assert.equal(await poll(), null);
  await enqueue("calendar", { command: "calendar" });
  const task = await poll();
  assert.deepEqual(task.arguments.kinds, ["class", "lab"]);
  const response = await submit(task, {
    command: "calendar", query: { kinds: ["class", "library"] },
    days: [{ date: "2026-10-21", items: [{ kind: "class", title: "课程" }, { kind: "library", seat: "隐藏" }] }],
    summary: { classes: 1, deadlines: 3, grades: 5 },
  });
  assert.equal(response.status, 200);
  const { data } = (await read(task)).body.result;
  assert.deepEqual(data.days[0].items, [{ kind: "class", title: "课程" }]);
  assert.deepEqual(data.query.kinds, ["class", "lab"]);
  assert.equal(data.summary.classes, 1);
  assert.equal(data.summary.deadlines, 0);
  assert.equal(data.summary.grades, undefined);
});

test("旧版日程错误和失败任务在读取及幂等重放时不变成空日程", async t => {
  const { site, token, enqueue, poll, submit, read } = await setup(t);
  const args = { command: "calendar", week: 17 };
  const error = { code: "bad_request", message: "没有第 17 周的校历" };
  for (const key of ["error", "failed"]) {
    await enqueue(key, args);
    const task = await poll();
    const response = key === "error"
      ? await submit(task, { command: "calendar", error })
      : await site.call("POST", `/api/v1/device/tasks/${task.requestId}/result`, {
        token, body: { leaseId: task.leaseId, status: "failed", error },
      });
    assert.equal(response.status, 200);
    for (const view of [await read(task), await enqueue(key, args)]) {
      const { result } = view.body;
      assert.deepEqual(result.data, key === "error" ? { command: "calendar", error } : {});
      if (key === "failed") assert.deepEqual(result.error, error);
    }
  }
});

test("旧版客户端返回超出范围的 status 与来源时，存储、读取和幂等重放均按当前授权过滤", async t => {
  const { site, token, enqueue, poll, submit, read } = await setup(t, ["schedule", "grades"]);
  const args = { command: "status" };
  await enqueue("status", args);
  const task = await poll();
  const data = {
    command: "status", currentWeek: 4, summary: {
      schedule: { sessions: 9 }, grades: { total: 12 }, mail: { unread: 2 }, library: { total: 1 },
    },
    freshness: { sources: [{ source: "courses" }, { source: "grades" }, { source: "mailUnread" }],
      stale: ["grades", "mailUnread"], unknown: ["courses"], failed: ["mailUnread"] },
  };
  assert.equal((await submit(task, data)).status, 200);
  const stored = site.env.DB.raw.prepare("SELECT result_json FROM tasks WHERE request_id = ?").get(task.requestId);
  assert.doesNotMatch(stored.result_json, /mail|library/);
  assert.equal((await read(task)).body.result.data.summary.grades.total, 12);
  // 模拟已保存的旧版未过滤结果，随后收窄 scope。
  site.env.DB.raw.prepare("UPDATE tasks SET result_json = ? WHERE request_id = ?")
    .run(JSON.stringify({ status: "succeeded", data }), task.requestId);
  await site.call("PUT", "/api/v1/device/scopes", { token, body: { scopes: ["schedule"] } });
  for (const res of [await read(task), await enqueue("status", args)]) {
    const result = res.body.result.data;
    assert.deepEqual(result.summary, { schedule: { sessions: 9 } });
    assert.deepEqual(result.freshness.sources, [{ source: "courses" }]);
    assert.deepEqual(result.freshness.failed, []);
    assert.deepEqual(result.freshness.stale, []);
    assert.deepEqual(result.freshness.unknown, ["courses"]);
  }
});

test("仅授权考试的设备不会返回课表周次和未授权刷新状态", async t => {
  const { enqueue, poll, submit, read } = await setup(t, ["exams"]);
  await enqueue("exam", { command: "calendar", kinds: ["exam"] });
  const task = await poll();
  await submit(task, { currentWeek: 5, days: [{ week: 5, items: [{ kind: "exam" }] }] });
  const { data } = (await read(task)).body.result;
  assert.equal(data.currentWeek, undefined);
  assert.equal(data.days[0].week, undefined);
  assert.equal(data.summary.exams, 1);
  await enqueue("refresh", {}, "refresh_all");
  const refresh = await poll();
  await submit(refresh, { refresh: { needsUserAction: true, sources: [
    { source: "exams", status: "success" }, { source: "courses", status: "needs_user_action" },
  ] } });
  assert.deepEqual((await read(refresh)).body.result.data.refresh,
    { sources: [{ source: "exams", status: "success" }], needsUserAction: false });
});

for (const change of ["撤权", "暂停"]) {
  test(`${change}后作废排队与执行中的任务，旧请求不能继续领取、续租或提交`, async t => {
    const { site, token, enqueue, poll, submit } = await setup(t, ["schedule", "mail"]);
    await enqueue("first", { messageId: "mail1" }, "mail_message");
    const task = await poll();
    await enqueue("next", { messageId: "mail2" }, "mail_message");
    const service = new RemoteService(site.env.DB, { now: () => site.clock.now });
    const staleDevice = await service.authenticateDevice(`Bearer ${token}`);
    const changed = change === "暂停"
      ? await site.call("PUT", "/api/v1/owner/queries", { owner: true, body: { paused: true } })
      : await site.call("PUT", "/api/v1/device/scopes", { token, body: { scopes: ["schedule"] } });
    assert.equal(changed.status, 200);
    assert.equal(await poll(), null);
    assert.equal((await service.poll(staleDevice)).task, null);
    assert.equal((await site.call("POST", `/api/v1/device/tasks/${task.requestId}/renew`,
      { token, body: { leaseId: task.leaseId } })).status, 409);
    assert.equal((await submit(task, { subject: "已撤销" })).status, 409);
    assert.equal(site.env.DB.raw.prepare("SELECT count(*) n FROM tasks WHERE status = 'revoked' AND result_json IS NULL").get().n, 2);
  });
}

test("撤回邮件权限后仍能正常领取已有作业查询", async t => {
  const { site, token, enqueue, poll } = await setup(t, ["assignments", "mail"]);
  await enqueue("mail", { messageId: "mail1" }, "mail_message");
  const retained = await enqueue("homework", { command: "homework" });
  const changed = await site.call("PUT", "/api/v1/device/scopes", { token, body: { scopes: ["assignments"] } });
  assert.equal(changed.status, 200);
  assert.equal((await poll()).requestId, retained.body.requestId);
  assert.equal(await poll(), null);
});

test("升级前已入队的超范围日程也不能交付", async t => {
  const { site, enqueue, poll } = await setup(t);
  const created = await enqueue("legacy", { command: "calendar" });
  site.env.DB.raw.prepare("UPDATE tasks SET arguments_json = ? WHERE request_id = ?")
    .run(JSON.stringify({ command: "calendar", kinds: ["library"] }), created.body.requestId);
  assert.equal(await poll(), null);
  assert.equal(site.env.DB.raw.prepare("SELECT status FROM tasks").get().status, "revoked");
});

test("MCP 拒绝跨站和纯文本，保留同源及无 Origin 的 JSON 客户端", async t => {
  const { site } = await setup(t);
  const post = headers => handle(new Request("https://site.example/mcp", {
    method: "POST", headers: { "content-type": "application/json; charset=utf-8", ...headers },
    body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/list" }),
  }), site.env);
  assert.equal((await post({})).status, 200);
  assert.equal((await post({ origin: "https://site.example" })).status, 200);
  assert.equal((await post({ origin: "https://other.example" })).status, 403);
  assert.equal((await post({ "sec-fetch-site": "cross-site" })).status, 403);
  assert.equal((await post({ "content-type": "text/plain" })).status, 415);
});

test("无声明长度或伪报长度时，在超过上限的分块处终止读取", async t => {
  const { site } = await setup(t);
  for (const path of ["/mcp", "/api/v1/device/pair"]) {
    let cancelled = false;
    let pulls = 0;
    const stream = new ReadableStream({
      pull(controller) {
        if (++pulls > 5) return controller.close();
        controller.enqueue(new Uint8Array(LIMITS.requestBytes));
      },
      cancel() { cancelled = true; },
    });
    const headers = { "content-type": "application/json" };
    if (path === "/mcp") headers["content-length"] = "1";
    const response = await handle(new Request(`https://site.example${path}`, {
      method: "POST", headers, body: stream, duplex: "half",
    }), site.env);
    assert.equal(response.status, 413);
    assert.equal(cancelled, true);
    assert.ok(pulls < 5);
  }
});

test("并发错码原子限流，其他设备不被连带锁定，窗口到期后可重试", async t => {
  const { site } = await setup(t);
  const invalid = { ...fixture("pair-request-v1.json"), pairingCode: "ZZZZ2222" };
  const pair = () => site.call("POST", "/api/v1/device/pair", { body: invalid });
  const attempts = await Promise.all(Array.from({ length: 14 }, pair));
  assert.equal(attempts.filter(r => r.status === 403).length, 10);
  assert.equal(attempts.filter(r => r.status === 429).length, 4);
  const other = await pairDevice(site, { accountBindingId: "other_binding_001", deviceName: "另一设备" });
  assert.ok(other.deviceId);
  site.clock.now += 601;
  assert.equal((await pair()).status, 403);
});

for (const action of ["撤销", "同设备重新配对"]) {
  test(`${action}时清除旧快照、附件和分块`, async t => {
    const { site, token, device } = await setup(t, ["schedule", "exams", "assignments"]);
    const path = "/api/v1/device/attachments/test_attachment";
    const attachment = { key: "test_attachment", assignmentId: "course_platform:1", attachmentId: "one",
      name: "example.txt", contentType: "text/plain", sizeBytes: 1, chunkCount: 1 };
    assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token, body: snapshotFor(device) })).status, 200);
    assert.equal((await site.call("PUT", path, { token, body: attachment })).status, 200);
    assert.equal((await site.call("PUT", path + "/chunks/0", { token, body: new Uint8Array([1]) })).status, 200);
    if (action === "撤销") {
      await site.call("POST", `/api/v1/owner/devices/${device.deviceId}/revoke`, { owner: true });
    } else {
      assert.ok((await pairDevice(site)).deviceId);
    }
    for (const name of ["snapshots", "attachments", "attachment_chunks"]) {
      assert.equal(site.env.DB.raw.prepare(`SELECT count(*) n FROM ${name} WHERE device_id = ?`).get(device.deviceId).n, 0);
    }
  });
}

test("畸形日程、考试快照与非法附件查询返回协议错误", async t => {
  const { site, token, device } = await setup(t, ["schedule", "exams", "assignments"]);
  for (const data of [{ schedule: { sessions: "x" } }, { schedule: { sessions: [{ kind: "library" }] } }, { exams: { items: {} } }]) {
    const res = await site.call("PUT", "/api/v1/device/snapshot", { token, body: snapshotFor(device, { data }) });
    assert.equal(res.status, 400);
  }
  const service = new RemoteService(site.env.DB);
  await assert.rejects(service.getAttachment("course_platform:1", {}), { code: "bad_request" });
  await assert.rejects(service.getAttachment("unknown:1", "one"), { code: "bad_request" });
});
