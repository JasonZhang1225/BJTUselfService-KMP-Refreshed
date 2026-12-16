-- 轻量用户态：学校作业忽略/完成覆盖，以及课程回放续播进度。
-- 两个资源都按 key 做 LWW（updatedAt 毫秒时间戳，较大者胜出），可安全重复执行。
CREATE TABLE IF NOT EXISTS user_assignment_overrides (
  assignment_key TEXT PRIMARY KEY NOT NULL,
  state TEXT NOT NULL CHECK (state IN ('ignored', 'completed', 'cleared')),
  updated_at INTEGER NOT NULL
);
--> statement-breakpoint
CREATE TABLE IF NOT EXISTS playback_progress (
  lesson_key TEXT PRIMARY KEY NOT NULL,
  position_ms INTEGER NOT NULL CHECK (position_ms >= 0),
  duration_ms INTEGER,
  updated_at INTEGER NOT NULL
);
--> statement-breakpoint
CREATE INDEX IF NOT EXISTS idx_user_assignment_overrides_updated ON user_assignment_overrides (updated_at);
--> statement-breakpoint
CREATE INDEX IF NOT EXISTS idx_playback_progress_updated ON playback_progress (updated_at);
--> statement-breakpoint
INSERT INTO template_meta (key, value) VALUES ('user_sync_schema', '1') ON CONFLICT(key) DO NOTHING;
--> statement-breakpoint
INSERT INTO template_meta (key, value) VALUES ('schema_migration', '0007')
ON CONFLICT(key) DO UPDATE SET value = excluded.value WHERE CAST(template_meta.value AS INTEGER) < 7;
