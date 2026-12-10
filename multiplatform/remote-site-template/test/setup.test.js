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

test('安装/升级提示词强制 Step 0 分流，并保留原地升级红线', () => {
  const setup = readFileSync(new URL('../SETUP.md', import.meta.url), 'utf8');
  const prompt = readFileSync(new URL('../PROMPT.md', import.meta.url), 'utf8');
  const upgrade = readFileSync(new URL('../UPGRADE.md', import.meta.url), 'utf8');
  for (const text of ['Step 0', '分支 A', '分支 B', '原地升级', '全新安装', 'schema_migration',
    '模板自带 `.openai/hosting.json` 不含 `project_id`', 'Site 绑定源分支当前远端 HEAD',
    '普通用户从正式 Release 模板包部署', '开发者从仓库分支升级', '只有用户明确授权提交/推送后才能运行']) {
    assert.ok(setup.includes(text), `SETUP.md 缺少 ${text}`);
  }
  for (const text of ['Step 0', '原地升级', '全新安装', '禁止重置', 'schema_migration',
    'project_id', 'plugin/plugin.json', 'App 绑定', 'templateVersion="2.0.4"',
    'commit_sha', '未提交或未推送']) {
    assert.ok(prompt.includes(text), `PROMPT.md 缺少 ${text}`);
  }
  for (const text of ['releaseVersion="2.0.4-Alpha"', 'templateVersion="2.0.4"',
    'Sites 保存/发布版本时会校验', '本地开发插件清单', '严禁把它整文件覆盖']) {
    assert.ok(upgrade.includes(text), `UPGRADE.md 缺少 ${text}`);
  }
  assert.equal(prompt.includes('releaseVersion` 与 `get_status` 的 `version.templateVersion` 为'), false);
});

test('SETUP.md 增量更新覆盖清单包含 fixtures/ 等完整模板文件且采用宽松匹配规则', () => {
  const setup = readFileSync(new URL('../SETUP.md', import.meta.url), 'utf8');
  assert.equal(setup.includes('- 用户未指定旧 Site 则新建'), false);
  assert.ok(setup.includes('名字相同或相近'));
  assert.ok(setup.includes('模板结构相似'));
  assert.ok(setup.includes('兼容已发布客户端旧提示词的冲突说明'));
  const upgradeSection = setup.slice(setup.indexOf('### 已有 Site 的增量更新'));
  for (const entry of [
    'src/', 'fixtures/', 'migrations/', 'drizzle/', 'plugin/', 'scripts/', 'test/',
    'package.json', 'README.md', 'SETUP.md', 'UPGRADE.md', 'PROMPT.md', 'agent-query-contract.md', '.gitignore', '.env.example',
  ]) {
    assert.ok(upgradeSection.includes(entry), `SETUP.md 增量更新清单缺少 ${entry}`);
  }
});
