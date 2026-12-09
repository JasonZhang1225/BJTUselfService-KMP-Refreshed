import test from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { DatabaseSync } from "node:sqlite";

const root = fileURLToPath(new URL("..", import.meta.url));
const read = (file) => readFileSync(join(root, "migrations", file), "utf8");

test("迁移文件只追加，不包含破坏性重建；升级靠 schema_migration 版本门控", () => {
  const files = readdirSync(join(root, "migrations")).filter((name) => name.endsWith(".sql")).sort();
  assert.deepEqual(files, [
    "0001_init.sql", "0002_multi_device.sql", "0003_attachments.sql",
    "0004_device_polling.sql", "0005_manual_assignments.sql", "0006_manual_assignment_completion.sql",
    "0007_user_sync_state.sql",
  ]);
  for (const file of files) {
    const sql = read(file);
    assert.equal(/DROP\s+(TABLE|DATABASE|INDEX)/i.test(sql), false, `${file} 不应包含 DROP`);
    assert.equal(/DELETE\s+FROM\s+template_meta/i.test(sql), false, `${file} 不应清空版本表`);
  }
  assert.match(read("0001_init.sql"), /CREATE TABLE IF NOT EXISTS/);
  assert.match(read("0001_init.sql"), /schema_migration/);
  assert.match(read("0006_manual_assignment_completion.sql"), /manual_assignment_schema/);
  assert.match(read("0007_user_sync_state.sql"), /CREATE TABLE IF NOT EXISTS/);
  assert.match(read("0007_user_sync_state.sql"), /user_sync_schema/);
  assert.match(readFileSync(join(root, "SETUP.md"), "utf8"), /schema_migration/);
  assert.match(readFileSync(join(root, "UPGRADE.md"), "utf8"), /schema_migration/);
});

test("0001..0006 已有数据升级 0007 无损，重复执行也安全", () => {
  const db = new DatabaseSync(":memory:");
  try {
    for (const file of ["0001_init.sql", "0002_multi_device.sql", "0003_attachments.sql",
      "0004_device_polling.sql", "0005_manual_assignments.sql", "0006_manual_assignment_completion.sql"]) {
      db.exec(read(file));
    }
    db.exec(`INSERT INTO manual_assignments
      (id, course_id, course_name, title, project, due_epoch, created_at, updated_at, revision, deleted, completed)
      VALUES ('keep_me_01', -1, '', '升级前的作业', '', 1792944000, 1792540800, 1792540800, 'rev_keep_me_01', 0, 1)`);
    db.exec(`INSERT INTO template_meta (key, value) VALUES ('owner_user_id', 'owner-fixture')
      ON CONFLICT(key) DO UPDATE SET value = excluded.value`);
    db.exec(read("0007_user_sync_state.sql"));
    assert.equal(db.prepare("SELECT value FROM template_meta WHERE key = 'schema_migration'").get().value, "0007");
    assert.equal(db.prepare("SELECT value FROM template_meta WHERE key = 'user_sync_schema'").get().value, "1");
    assert.equal(db.prepare("SELECT value FROM template_meta WHERE key = 'owner_user_id'").get().value, "owner-fixture");
    assert.equal(db.prepare("SELECT title FROM manual_assignments WHERE id = 'keep_me_01'").get().title, "升级前的作业");
    assert.equal(db.prepare("SELECT count(*) AS n FROM user_assignment_overrides").get().n, 0);
    db.exec(read("0007_user_sync_state.sql"));
    assert.equal(db.prepare("SELECT count(*) AS n FROM playback_progress").get().n, 0);
  } finally {
    db.close();
  }
});
