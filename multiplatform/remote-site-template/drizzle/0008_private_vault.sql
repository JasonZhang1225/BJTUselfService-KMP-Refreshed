-- One private Site is bound to one school account. Device bindings are not shared.
CREATE TABLE IF NOT EXISTS private_vault (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  version INTEGER NOT NULL CHECK (version > 0),
  ciphertext TEXT NOT NULL
);
--> statement-breakpoint
CREATE TABLE IF NOT EXISTS vault_transfer (
  issuer TEXT PRIMARY KEY,
  ticket TEXT NOT NULL UNIQUE,
  ciphertext TEXT NOT NULL,
  expires_at INTEGER NOT NULL
);
--> statement-breakpoint
INSERT INTO template_meta (key, value) VALUES ('schema_migration', '0008')
ON CONFLICT(key) DO UPDATE SET value = excluded.value WHERE CAST(template_meta.value AS INTEGER) < 8;
