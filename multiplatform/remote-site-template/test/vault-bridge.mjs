// Local integration harness. Device credentials stay inside the fixture process.
import { createInterface } from "node:readline";
import { createSite, pairDevice } from "./helpers.js";

const site = createSite();
const devices = [await pairDevice(site), await pairDevice(site, {
  deviceName: "Second", accountBindingId: "bind_secondDevice01",
})];
try {
  for await (const line of createInterface({ input: process.stdin })) {
    const { method, binding, body } = JSON.parse(line);
    const device = devices.find(d => d.accountBindingId === binding);
    const result = await site.call(method, "/api/v1/device/private-vault", {
      token: device.deviceToken, body: method === "GET" ? undefined : body,
      headers: { "x-bjtu-protocol": "1", "x-bjtu-scopes-revision": "1", "x-bjtu-account-binding": binding },
    });
    console.log(JSON.stringify({ status: result.status, body: result.body }));
  }
} finally { site.env.DB.raw.close(); }
