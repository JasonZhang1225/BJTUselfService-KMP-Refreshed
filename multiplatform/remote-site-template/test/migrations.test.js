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
    "0007_user_sync_state.sql", "0008_private_vault.sql",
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

for (const mode of ["whole", "drizzle"]) {
  test(`0006 → 0007 (${mode}) preserves rows, creates both resources and does not roll back newer versions`, () => {
    const db = new DatabaseSync(":memory:");
    try {
      const files = readdirSync(join(root, "migrations")).filter(name => name.endsWith(".sql")).sort();
      files.splice(files.indexOf("0007_user_sync_state.sql") + 1);
      const upgrade = files.at(-1);
      const drizzle = name => readFileSync(join(root, "drizzle", name), "utf8");
      assert.equal(drizzle(upgrade), read(upgrade));
      function apply(name) {
        if (mode === "whole") db.exec(read(name));
        else {
          const statements = drizzle(name).split("--> statement-breakpoint").map(sql => sql.trim()).filter(Boolean);
          if (name === upgrade) assert.equal(statements.length, 6);
          // Each Drizzle entry goes through prepare/run, which accepts only one statement per segment.
          for (const statement of statements) db.prepare(statement).run();
        }
      }
      for (const file of files.slice(0, -1)) apply(file);
      db.exec(`INSERT INTO manual_assignments
        (id, course_id, course_name, title, project, due_epoch, created_at, updated_at, revision, deleted, completed)
        VALUES ('keep_me_01', -1, '', 'Existing assignment', '', 1792944000, 1792540800, 1792540800, 'rev_keep_me_01', 0, 1)`);
      db.exec("INSERT INTO template_meta (key, value) VALUES ('owner_user_id', 'owner-fixture')");
      const meta = (key) => db.prepare("SELECT value FROM template_meta WHERE key = ?").get(key).value;
      assert.equal(meta("schema_migration"), "0006");
      apply(upgrade);
      assert.equal(meta("schema_migration"), "0007");
      assert.equal(meta("user_sync_schema"), "1");
      assert.equal(meta("owner_user_id"), "owner-fixture");
      assert.equal(db.prepare("SELECT title FROM manual_assignments WHERE id = 'keep_me_01'").get().title, "Existing assignment");
      for (const table of ["user_assignment_overrides", "playback_progress"]) {
        assert.equal(db.prepare("SELECT type FROM sqlite_master WHERE name = ?").get(table).type, "table");
        assert.equal(db.prepare("SELECT type FROM sqlite_master WHERE name = ? AND tbl_name = ?")
          .get(`idx_${table}_updated`, table).type, "index");
      }
      apply(upgrade);
      assert.equal(meta("schema_migration"), "0007");
      db.exec("UPDATE template_meta SET value = '0008' WHERE key = 'schema_migration'");
      db.exec("UPDATE template_meta SET value = '2' WHERE key = 'user_sync_schema'");
      apply(upgrade);
      assert.equal(meta("schema_migration"), "0008");
      assert.equal(meta("user_sync_schema"), "2");
    } finally {
      db.close();
    }
  });
}
