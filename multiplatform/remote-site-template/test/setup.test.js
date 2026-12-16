import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createSite, fixture } from './helpers.js';
import { page } from '../src/page.js';
import { createRefreshMonitor } from '../src/refresh-monitor.js';

test('干净私人实例首次可信登录后可自行生成配对信息；机器和其他身份不能领取', async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  delete site.env.OWNER_TOKEN;
  site.env.OWNER_PRIVATE_BOOTSTRAP = 'true';
  site.env.SITE_DEVICE_ACCESS = 'fixture-platform-access';
  const endpoint = '/api/v1/owner/connection';
  assert.equal((await site.call('POST', endpoint)).status, 401);
  const headers = { 'oai-authenticated-user-id': 'owner-fixture' };
  const result = await site.call('POST', endpoint, { headers });
  assert.equal(result.status, 200);
  const info = JSON.parse(result.body.connectionCode.replace('bjtuss-pair-v1:', ''));
  assert.equal(info.siteUrl, 'https://site.example');
  assert.equal(info.platformAccess, site.env.SITE_DEVICE_ACCESS);
  assert.equal(info.expiresAt, site.clock.now + 600);
  assert.match(info.pairingCode, /^[A-Z2-9]{8}$/);
  assert.equal((await site.call('POST', endpoint, { headers: { 'oai-authenticated-user-id': 'other-fixture' } })).status, 401);
  assert.equal(page.includes(site.env.SITE_DEVICE_ACCESS), false, 'HTML 不嵌入运行时机密');
  const body = { ...fixture("pair-request-v1.json"), protocolVersion: 1, pairingCode: info.pairingCode, deviceName: 'fixture', accountBindingId: 'bind_fixture0001', scopes: ['schedule'] };
  assert.equal((await site.call('POST', '/api/v1/device/pair', { body })).status, 200);
  assert.equal((await site.call('POST', '/api/v1/device/pair', { body })).status, 403);
  assert.equal(site.env.DB.raw.prepare("SELECT value FROM template_meta WHERE key = 'owner_user_id'").get().value, 'owner-fixture');
});

test('缺少连接机密时明确报部署配置错误且不消耗配对码', async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const response = await site.call('POST', '/api/v1/owner/connection', { owner: true });
  assert.equal(response.status, 503);
  assert.equal(response.body.error.code, 'device_access_not_configured');
  assert.equal(site.env.DB.raw.prepare('SELECT count(*) AS n FROM pairing_codes').get().n, 0);
});

for (const [status, code] of [[401, 'sign_in_required'], [403, 'unauthorized'], [503, 'owner_auth_not_configured']]) {
  test(`页面遇到 ${code} 显示真实原因并停轮询；处理后可手动恢复`, async () => {
    let broken = true, scheduled = 0;
    const messages = [];
    const monitor = createRefreshMonitor({
      api: async () => { if (broken) throw Object.assign(Error(code), { status, code }); return { devices: [], latestRefreshTask: null }; },
      onStatus() {}, onTask() {}, onBusy() {}, onError: m => messages.push(m),
      setTimer: () => ++scheduled, clearTimer() {},
    });
    monitor.start(); await monitor.poll();
    assert.equal(messages.at(-1), code);
    assert.equal(scheduled, 0);
    broken = false; await monitor.wake();
    assert.equal(scheduled, 1);
    monitor.stop();
  });
}

const guide = (file) => readFileSync(new URL('../' + file, import.meta.url), 'utf8');
const prompt = guide('PROMPT.md');
const setup = guide('SETUP.md');
const upgrade = guide('UPGRADE.md');

test('安装提示词固定发布来源，无法确定原站时不得新建', () => {
  for (const text of [prompt, setup]) {
    assert.ok(text.includes('/tree/v2.0.4-Expressive/multiplatform/remote-site-template'));
    assert.doesNotMatch(text, /tree\/main|优先最近活跃/);
    for (const term of ['多个候选', '停止', 'owner-private', 'project_id', '已配对设备无需重配']) {
      assert.ok(text.includes(term), term);
    }
  }
  for (const term of ['原地升级', '禁止重置', 'schema_migration', '0007', 'plugin_id', 'App 绑定',
    'plugin/plugin.json', '不降级', '不要替我生成', '学校数据只读']) assert.ok(prompt.includes(term), term);
  for (const term of ['原地升级', '全新安装', 'OWNER_PRIVATE_BOOTSTRAP', 'SITE_DEVICE_ACCESS',
    'commit_sha', 'Site 绑定源分支当前远端 HEAD', '插件版本独立', '不另建插件']) assert.ok(setup.includes(term), term);
});

test('升级保留实例身份、迁移历史和原插件，禁止双跑迁移', () => {
  for (const term of ['原站', 'schema_migration', '0006_manual_assignment_completion.sql',
    '0007_user_sync_state.sql', '不要同时执行', '不可改写', '保留原插件', '严禁把它整文件覆盖',
    'src/', 'fixtures/', 'migrations/', 'drizzle/', 'plugin/', 'scripts/', 'test/',
    'package.json', 'README.md', 'SETUP.md', 'UPGRADE.md', 'PROMPT.md', 'agent-query-contract.md',
    '.gitignore', '.env.example']) assert.ok(upgrade.includes(term), term);
  for (const text of [setup, upgrade, prompt]) {
    assert.doesNotMatch(text, /插件版本.{0,8}2\.0\.4-Expressive/);
  }
});

test('私人站点区分站点授权、插件调用和工具列表验证', () => {
  for (const term of ['OAI-Sites-Authorization', '不跟随重定向', '已连接的原插件', 'get_status',
    'tools/list', 'MCP_TOOLS', '401', '待连接']) assert.ok(setup.includes(term), term);
});
