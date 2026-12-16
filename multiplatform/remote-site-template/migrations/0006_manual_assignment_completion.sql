ALTER TABLE manual_assignments ADD COLUMN completed INTEGER NOT NULL DEFAULT 0 CHECK (completed IN (0, 1));
UPDATE template_meta SET value = '2' WHERE key = 'manual_assignment_schema';
INSERT OR REPLACE INTO template_meta (key, value) VALUES ('schema_migration', '0006');
