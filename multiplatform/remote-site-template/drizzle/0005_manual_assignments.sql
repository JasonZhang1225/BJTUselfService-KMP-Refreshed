CREATE TABLE manual_assignments (
  id TEXT PRIMARY KEY NOT NULL,
  course_id INTEGER NOT NULL,
  course_name TEXT NOT NULL,
  title TEXT NOT NULL,
  project TEXT NOT NULL,
  due_epoch INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  revision TEXT NOT NULL,
  deleted INTEGER NOT NULL CHECK (deleted IN (0, 1))
);
--> statement-breakpoint
INSERT INTO template_meta (key, value) VALUES ('manual_assignment_schema', '1');
--> statement-breakpoint
INSERT OR REPLACE INTO template_meta (key, value) VALUES ('schema_migration', '0005');
