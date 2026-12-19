import test from "node:test";
import assert from "node:assert/strict";
import { createSite, pairDevice } from "./helpers.js";
import { readFileSync } from "node:fs";

const path = "/api/v1/device/private-vault";
const ciphertext = "A".repeat(80);
const ticket = "b".repeat(64);
async function fixture(t) {
  const site = createSite();
  t.after(() => site.env.DB.raw.close());
  const a = await pairDevice(site);
  const b = await pairDevice(site, { deviceName: "Second", accountBindingId: "bind_secondDevice01" });
  function send(device, method, body, patch = {}) {
    return site.call(method, path, { token: device.deviceToken, body, headers: {
      "x-bjtu-protocol": "1", "x-bjtu-account-binding": device.accountBindingId,
      "x-bjtu-scopes-revision": "1", ...patch,
    } });
  }
  return { site, a, b, send };
}

test("device-only vault, strict schema, receipt and CAS across distinct device bindings", async t => {
  const { site, a, b, send } = await fixture(t);
  assert.equal((await site.call("GET", path, {owner:true})).status, 401);
  assert.equal((await send(a,"GET",undefined,{"x-bjtu-account-binding": b.accountBindingId})).status,403);
  assert.equal((await send(a,"GET")).body.version,0);
  const first = {version:0,ciphertext};
  assert.equal((await send(a,"PUT",{...first,password:"fixture"})).status,400);
  assert.equal((await send(a,"PUT",first)).body.version,1);
  assert.equal((await send(a,"PUT",first)).body.version,1);
  assert.deepEqual((await send(b,"GET")).body,{version:1,ciphertext});
  const writes = await Promise.all([a,b].map((d,i) => send(d,"PUT",{version:1,ciphertext:ciphertext+i})));
  assert.deepEqual(writes.map(r => r.status).sort(),[200,409]);
  assert.equal((await send(a,"GET")).body.version,2);
  assert.equal(JSON.stringify((await site.call("GET","/api/v1/owner/dashboard",{owner:true})).body).includes(ciphertext),false);
  const db = site.env.DB.raw;
  for(const dir of ["migrations","drizzle"]) {
    const sql = readFileSync(new URL("../"+dir+"/0008_private_vault.sql",import.meta.url),"utf8");
    for(const stmt of sql.split("--> statement-breakpoint")) db.prepare(stmt).run();
    assert.equal((await send(b,"GET")).body.version,2);
  }
  assert.equal((await site.call("DELETE","/api/v1/owner/data",{owner:true})).status,200);
  assert.equal((await send(a,"GET")).body.version,0);
});

test("QR grant is single-use, expires, rejects self, cancellation and revoked issuers", async t => {
  const { site, a, b, send } = await fixture(t);
  const offer = () => send(a,"POST",{action:"offer",ticket,ciphertext});
  const claim = device => send(device,"POST",{action:"claim",ticket});
  assert.equal((await offer()).status,200);
  assert.equal((await claim(a)).status,410);
  assert.equal((await claim(b)).body.ciphertext,ciphertext);
  assert.equal((await claim(b)).status,410);
  await offer();
  site.clock.now += 120;
  assert.equal((await claim(b)).status,410);
  await offer();
  await send(a,"POST",{action:"cancel",ticket});
  assert.equal((await claim(b)).status,410);
  await offer();
  site.env.DB.raw.prepare("UPDATE devices SET revoked_at=1 WHERE device_id=?").run(a.deviceId);
  assert.equal((await claim(b)).status,410);
  assert.equal((await send(a,"GET")).status,401);
});

test("missing migration cannot accept a password write; previous snapshot routes still work", async t => {
  const {site, a, send} = await fixture(t);
  const db = site.env.DB.raw;
  db.exec("UPDATE template_meta SET value='0007' WHERE key='schema_migration'");
  assert.equal((await send(a, "PUT", {version:0, ciphertext})).status, 426);
  assert.equal(db.prepare("SELECT count(*) AS n FROM private_vault").get().n, 0);
  assert.equal((await site.call("GET", "/api/v1/device/manual-assignments", {token:a.deviceToken, headers:{"x-bjtu-protocol":"1"}})).status, 200);
});
