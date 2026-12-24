import type { Client } from "@libsql/client";

/**
 * Database migrations, applied in order and recorded in `schema_migrations`.
 * Never edit a migration that has been deployed: add a new one instead.
 * Every statement is idempotent (IF NOT EXISTS) so that two instances starting
 * at the same time cannot break the schema.
 */
export const MIGRATIONS: { version: number; name: string; statements: string[] }[] = [
  {
    version: 1,
    name: "init",
    statements: [
      // Anonymous Ardoise accounts: no École Directe identifier is ever stored.
      `CREATE TABLE IF NOT EXISTS users (
        id            TEXT PRIMARY KEY,
        token_hash    TEXT NOT NULL UNIQUE,
        friend_code   TEXT NOT NULL UNIQUE,
        display_name  TEXT NOT NULL DEFAULT '',
        class_name    TEXT NOT NULL DEFAULT '',
        avatar_color  INTEGER NOT NULL DEFAULT 0,
        app_version   TEXT,
        created_at    INTEGER NOT NULL,
        last_seen     INTEGER NOT NULL
      )`,
      `CREATE TABLE IF NOT EXISTS friend_requests (
        id            TEXT PRIMARY KEY,
        from_user     TEXT NOT NULL,
        to_user       TEXT NOT NULL,
        status        TEXT NOT NULL CHECK (status IN ('pending', 'accepted', 'declined')),
        created_at    INTEGER NOT NULL,
        responded_at  INTEGER,
        UNIQUE (from_user, to_user)
      )`,
      `CREATE INDEX IF NOT EXISTS idx_requests_to ON friend_requests (to_user, status)`,
      `CREATE INDEX IF NOT EXISTS idx_requests_from ON friend_requests (from_user, status)`,
      // One row per pair, smallest id first, so a friendship cannot be duplicated.
      `CREATE TABLE IF NOT EXISTS friendships (
        user_a      TEXT NOT NULL,
        user_b      TEXT NOT NULL,
        created_at  INTEGER NOT NULL,
        PRIMARY KEY (user_a, user_b),
        CHECK (user_a < user_b)
      )`,
      `CREATE INDEX IF NOT EXISTS idx_friendships_b ON friendships (user_b)`,
      // Timetable shared with accepted friends only, with an expiry date.
      `CREATE TABLE IF NOT EXISTS shares (
        user_id     TEXT PRIMARY KEY,
        payload     TEXT NOT NULL,
        expires_at  INTEGER NOT NULL,
        updated_at  INTEGER NOT NULL
      )`,
      `CREATE TABLE IF NOT EXISTS prefs (
        user_id     TEXT PRIMARY KEY,
        data        TEXT NOT NULL,
        updated_at  INTEGER NOT NULL
      )`,
      `CREATE TABLE IF NOT EXISTS legal_documents (
        kind              TEXT NOT NULL CHECK (kind IN ('cgu', 'privacy')),
        version           INTEGER NOT NULL,
        label             TEXT NOT NULL,
        title             TEXT NOT NULL,
        summary           TEXT NOT NULL DEFAULT '',
        content           TEXT NOT NULL,
        requires_consent  INTEGER NOT NULL DEFAULT 1,
        published_at      INTEGER NOT NULL,
        PRIMARY KEY (kind, version)
      )`,
      // Acceptance history (one row per document version accepted).
      `CREATE TABLE IF NOT EXISTS consents (
        id           INTEGER PRIMARY KEY AUTOINCREMENT,
        user_id      TEXT NOT NULL,
        kind         TEXT NOT NULL,
        version      INTEGER NOT NULL,
        accepted_at  INTEGER NOT NULL,
        recorded_at  INTEGER NOT NULL,
        app_version  TEXT,
        UNIQUE (user_id, kind, version)
      )`,
      `CREATE INDEX IF NOT EXISTS idx_consents_user ON consents (user_id)`,
      `CREATE TABLE IF NOT EXISTS rate_limits (
        bucket    TEXT PRIMARY KEY,
        count     INTEGER NOT NULL,
        reset_at  INTEGER NOT NULL
      )`,
    ],
  },
];

export async function migrate(db: Client): Promise<number[]> {
  await db.execute(
    `CREATE TABLE IF NOT EXISTS schema_migrations (
      version INTEGER PRIMARY KEY, name TEXT NOT NULL, applied_at INTEGER NOT NULL
    )`,
  );
  const done = new Set((await db.execute("SELECT version FROM schema_migrations")).rows.map((r) => Number(r.version)));
  const applied: number[] = [];
  for (const m of MIGRATIONS) {
    if (done.has(m.version)) continue;
    await db.batch(
      [
        ...m.statements,
        {
          sql: "INSERT OR IGNORE INTO schema_migrations (version, name, applied_at) VALUES (?, ?, ?)",
          args: [m.version, m.name, Math.floor(Date.now() / 1000)],
        },
      ],
      "write",
    );
    applied.push(m.version);
  }
  return applied;
}
