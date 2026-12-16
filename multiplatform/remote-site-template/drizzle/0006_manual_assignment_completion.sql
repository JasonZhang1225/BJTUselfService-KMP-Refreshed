ALTER TABLE manual_assignments ADD COLUMN completed INTEGER NOT NULL DEFAULT 0 CHECK (completed IN (0, 1));
--> statement-breakpoint
UPDATE template_meta SET value = '2' WHERE key = 'manual_assignment_schema';
--> statement-breakpoint
INSERT OR REPLACE INTO template_meta (key, value) VALUES ('schema_migration', '0006');
