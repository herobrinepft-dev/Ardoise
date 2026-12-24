import type { Client, InStatement, ResultSet, Row } from "@libsql/client";

/**
 * Ardoise social API.
 *
 * Identity: on first use the app registers an anonymous account and receives a random
 * secret token (shown to nobody, stored encrypted on the phone). Only its SHA-256 hash is
 * kept here. No École Directe identifier, login or password ever reaches this server.
 */

export const API_VERSION = 1;
const CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"; // no 0/O, 1/I
const LIMITS = {
  maxFriends: 300,
  maxPendingOut: 50,
  declinedCooldown: 7 * 86400,
  sharePayload: 120_000,
  prefsPayload: 16_000,
  nameLength: 30,
  classLength: 20,
};

export interface Deps {
  db: Client;
  now?: () => number; // seconds
  clientIp?: string;
}

export class ApiError extends Error {
  status: number;
  code: string;
  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

// ---------------------------------------------------------------------------
// Helpers

const enc = new TextEncoder();

async function sha256(s: string): Promise<string> {
  const d = await crypto.subtle.digest("SHA-256", enc.encode(s));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function randomBytes(n: number): Uint8Array {
  const b = new Uint8Array(n);
  crypto.getRandomValues(b);
  return b;
}

function base64url(b: Uint8Array): string {
  let s = "";
  b.forEach((x) => (s += String.fromCharCode(x)));
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function newFriendCode(): string {
  // 8 symbols from a 32-letter alphabet: 2^40 possibilities.
  return [...randomBytes(8)].map((x) => CODE_ALPHABET[x % 32]).join("");
}

export function normalizeCode(input: string): string {
  return input.toUpperCase().replace(/[^0-9A-Z]/g, "");
}

export function formatCode(code: string): string {
  return code.length === 8 ? `${code.slice(0, 4)}-${code.slice(4)}` : code;
}

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

function cleanText(v: unknown, max: number): string {
  if (typeof v !== "string") return "";
  // No control characters, collapse whitespace.
  return v.replace(/[\u0000-\u001f\u007f]/g, "").replace(/\s+/g, " ").trim().slice(0, max);
}

async function body(req: Request, max = 200_000): Promise<Record<string, unknown>> {
  const text = await req.text();
  if (text.length > max) throw new ApiError(413, "too_large", "Requête trop volumineuse.");
  if (!text) return {};
  try {
    const v = JSON.parse(text);
    if (v && typeof v === "object" && !Array.isArray(v)) return v as Record<string, unknown>;
  } catch { /* handled below */ }
  throw new ApiError(400, "bad_json", "Requête invalide.");
}

/** Retries transient Turso/network failures (not SQL errors) with a short backoff. */
async function withRetry<T>(fn: () => Promise<T>): Promise<T> {
  let last: unknown;
  for (let i = 0; i < 3; i++) {
    try {
      return await fn();
    } catch (e) {
      last = e;
      const msg = String((e as Error)?.message ?? e);
      const transient = /fetch failed|network|ECONN|ETIMEDOUT|socket|502|503|504|timeout/i.test(msg) &&
        !/SQLITE_CONSTRAINT|SQL_PARSE|no such/i.test(msg);
      if (!transient) throw e;
      await new Promise((r) => setTimeout(r, 150 * 2 ** i));
    }
  }
  throw last;
}

class Db {
  c: Client;
  constructor(c: Client) {
    this.c = c;
  }
  exec(sql: string, args: unknown[] = []): Promise<ResultSet> {
    return withRetry(() => this.c.execute({ sql, args: args as never }));
  }
  async one(sql: string, args: unknown[] = []): Promise<Row | undefined> {
    return (await this.exec(sql, args)).rows[0];
  }
  batch(stmts: InStatement[], mode: "read" | "write" = "write"): Promise<ResultSet[]> {
    return withRetry(() => this.c.batch(stmts, mode));
  }
}

// ---------------------------------------------------------------------------
// Router

type Ctx = { db: Db; now: number; req: Request; ip: string };
type Handler = (c: Ctx, params: Record<string, string>) => Promise<Response>;
type AuthedHandler = (c: Ctx & { user: Row }, params: Record<string, string>) => Promise<Response>;

const routes: { method: string; pattern: RegExp; keys: string[]; handler: Handler }[] = [];

function route(method: string, path: string, handler: Handler) {
  const keys: string[] = [];
  const pattern = new RegExp("^" + path.replace(/:(\w+)/g, (_, k) => (keys.push(k), "([^/]+)")) + "/?$");
  routes.push({ method, pattern, keys, handler });
}

function authed(h: AuthedHandler): Handler {
  return async (c, p) => {
    const auth = c.req.headers.get("authorization") ?? "";
    const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
    if (token.length < 20) throw new ApiError(401, "unauthorized", "Session Ardoise manquante.");
    const user = await c.db.one("SELECT * FROM users WHERE token_hash = ?", [await sha256(token)]);
    if (!user) throw new ApiError(401, "unauthorized", "Compte Ardoise introuvable ou supprimé.");
    if (Number(user.last_seen) < c.now - 3600) {
      await c.db.exec("UPDATE users SET last_seen = ? WHERE id = ?", [c.now, user.id]);
    }
    return h({ ...c, user }, p);
  };
}

/** Fixed-window rate limit stored in the database (works across Worker instances). */
async function limit(c: Ctx, bucket: string, max: number, windowSec: number, message: string) {
  const r = await c.db.one(
    `INSERT INTO rate_limits (bucket, count, reset_at) VALUES (?, 1, ?)
     ON CONFLICT (bucket) DO UPDATE SET
       count = CASE WHEN reset_at <= ? THEN 1 ELSE count + 1 END,
       reset_at = CASE WHEN reset_at <= ? THEN excluded.reset_at ELSE reset_at END
     RETURNING count`,
    [bucket, c.now + windowSec, c.now, c.now],
  );
  if (Number(r?.count ?? 0) > max) throw new ApiError(429, "rate_limited", message);
}

export async function handle(req: Request, deps: Deps): Promise<Response> {
  const url = new URL(req.url);
  const now = deps.now ? deps.now() : Math.floor(Date.now() / 1000);
  const c: Ctx = { db: new Db(deps.db), now, req, ip: deps.clientIp ?? "" };
  try {
    for (const r of routes) {
      if (r.method !== req.method) continue;
      const m = url.pathname.match(r.pattern);
      if (!m) continue;
      const params: Record<string, string> = {};
      r.keys.forEach((k, i) => (params[k] = decodeURIComponent(m[i + 1])));
      return await r.handler(c, params);
    }
    throw new ApiError(404, "not_found", "Route inconnue.");
  } catch (e) {
    if (e instanceof ApiError) return json({ error: e.code, message: e.message }, e.status);
    console.error("internal error", (e as Error)?.message);
    return json({ error: "internal", message: "Le serveur Ardoise a rencontré un problème. Réessaie dans un instant." }, 500);
  }
}

// ---------------------------------------------------------------------------
// Accounts

function profile(u: Row) {
  return {
    id: u.id,
    display_name: u.display_name,
    class_name: u.class_name,
    avatar_color: Number(u.avatar_color),
    friend_code: formatCode(String(u.friend_code)),
    created_at: Number(u.created_at),
  };
}

route("GET", "/v1/health", async () => json({ ok: true, api: API_VERSION }));

route("POST", "/v1/register", async (c) => {
  const b = await body(c.req, 4000);
  await limit(c, "reg:" + (await sha256("ip|" + c.ip)).slice(0, 24), 10, 3600,
    "Trop de comptes créés depuis ce réseau. Réessaie dans une heure.");
  const token = base64url(randomBytes(32));
  const id = crypto.randomUUID();
  const name = cleanText(b.display_name, LIMITS.nameLength);
  const cls = cleanText(b.class_name, LIMITS.classLength);
  const color = Number.isInteger(b.avatar_color) ? Math.abs(Number(b.avatar_color)) % 64 : 0;
  const appVersion = cleanText(b.app_version, 20);
  for (let attempt = 0; attempt < 5; attempt++) {
    const code = newFriendCode();
    try {
      await c.db.exec(
        `INSERT INTO users (id, token_hash, friend_code, display_name, class_name, avatar_color, app_version, created_at, last_seen)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [id, await sha256(token), code, name, cls, color, appVersion, c.now, c.now],
      );
      const u = await c.db.one("SELECT * FROM users WHERE id = ?", [id]);
      return json({ token, user: profile(u!) }, 201);
    } catch (e) {
      if (!/UNIQUE/i.test(String((e as Error).message))) throw e; // code collision: try another one
    }
  }
  throw new ApiError(503, "code_exhausted", "Impossible de générer un code. Réessaie.");
});

route("GET", "/v1/me", authed(async (c) => json({ user: profile(c.user) })));

route("PATCH", "/v1/me", authed(async (c) => {
  const b = await body(c.req, 4000);
  const name = b.display_name !== undefined ? cleanText(b.display_name, LIMITS.nameLength) : String(c.user.display_name);
  const cls = b.class_name !== undefined ? cleanText(b.class_name, LIMITS.classLength) : String(c.user.class_name);
  const color = Number.isInteger(b.avatar_color) ? Math.abs(Number(b.avatar_color)) % 64 : Number(c.user.avatar_color);
  const appVersion = b.app_version !== undefined ? cleanText(b.app_version, 20) : c.user.app_version;
  await c.db.exec("UPDATE users SET display_name = ?, class_name = ?, avatar_color = ?, app_version = ? WHERE id = ?",
    [name, cls, color, appVersion, c.user.id]);
  return json({ user: profile((await c.db.one("SELECT * FROM users WHERE id = ?", [c.user.id]))!) });
}));

route("POST", "/v1/me/code", authed(async (c) => {
  await limit(c, "newcode:" + c.user.id, 5, 86400, "Tu as déjà changé de code plusieurs fois aujourd'hui.");
  for (let attempt = 0; attempt < 5; attempt++) {
    try {
      await c.db.exec("UPDATE users SET friend_code = ? WHERE id = ?", [newFriendCode(), c.user.id]);
      return json({ user: profile((await c.db.one("SELECT * FROM users WHERE id = ?", [c.user.id]))!) });
    } catch (e) {
      if (!/UNIQUE/i.test(String((e as Error).message))) throw e;
    }
  }
  throw new ApiError(503, "code_exhausted", "Impossible de générer un code. Réessaie.");
}));

/** Right to erasure: deletes the account and everything attached to it. */
route("DELETE", "/v1/me", authed(async (c) => {
  const id = c.user.id;
  await c.db.batch([
    { sql: "DELETE FROM friendships WHERE user_a = ? OR user_b = ?", args: [id, id] },
    { sql: "DELETE FROM friend_requests WHERE from_user = ? OR to_user = ?", args: [id, id] },
    { sql: "DELETE FROM shares WHERE user_id = ?", args: [id] },
    { sql: "DELETE FROM prefs WHERE user_id = ?", args: [id] },
    { sql: "DELETE FROM consents WHERE user_id = ?", args: [id] },
    { sql: "DELETE FROM users WHERE id = ?", args: [id] },
  ]);
  return json({ deleted: true });
}));

// ---------------------------------------------------------------------------
// Friends

function pair(a: string, b: string): [string, string] {
  return a < b ? [a, b] : [b, a];
}

function person(r: Row) {
  return {
    id: r.uid,
    display_name: r.display_name || "Ami·e",
    class_name: r.class_name,
    avatar_color: Number(r.avatar_color),
  };
}

route("GET", "/v1/friends", authed(async (c) => {
  const me = c.user.id;
  const [friends, incoming, outgoing] = await c.db.batch([
    {
      sql: `SELECT u.id AS uid, u.display_name, u.class_name, u.avatar_color, f.created_at AS since,
                   s.payload, s.expires_at, s.updated_at AS share_updated
            FROM friendships f
            JOIN users u ON u.id = CASE WHEN f.user_a = ? THEN f.user_b ELSE f.user_a END
            LEFT JOIN shares s ON s.user_id = u.id AND s.expires_at > ?
            WHERE f.user_a = ? OR f.user_b = ?
            ORDER BY u.display_name COLLATE NOCASE`,
      args: [me, c.now, me, me],
    },
    {
      sql: `SELECT r.id AS rid, r.created_at, u.id AS uid, u.display_name, u.class_name, u.avatar_color
            FROM friend_requests r JOIN users u ON u.id = r.from_user
            WHERE r.to_user = ? AND r.status = 'pending' ORDER BY r.created_at DESC`,
      args: [me],
    },
    {
      sql: `SELECT r.id AS rid, r.created_at, u.id AS uid, u.display_name, u.class_name, u.avatar_color
            FROM friend_requests r JOIN users u ON u.id = r.to_user
            WHERE r.from_user = ? AND r.status = 'pending' ORDER BY r.created_at DESC`,
      args: [me],
    },
  ], "read");
  return json({
    friends: friends.rows.map((r) => ({
      ...person(r),
      since: Number(r.since),
      share: r.payload ? { payload: r.payload, expires_at: Number(r.expires_at), updated_at: Number(r.share_updated) } : null,
    })),
    incoming: incoming.rows.map((r) => ({ id: r.rid, created_at: Number(r.created_at), from: person(r) })),
    outgoing: outgoing.rows.map((r) => ({ id: r.rid, created_at: Number(r.created_at), to: person(r) })),
  });
}));

async function makeFriends(c: Ctx, a: string, b: string) {
  const [x, y] = pair(a, b);
  await c.db.batch([
    { sql: "INSERT OR IGNORE INTO friendships (user_a, user_b, created_at) VALUES (?, ?, ?)", args: [x, y, c.now] },
    {
      sql: `UPDATE friend_requests SET status = 'accepted', responded_at = ?
            WHERE status = 'pending' AND ((from_user = ? AND to_user = ?) OR (from_user = ? AND to_user = ?))`,
      args: [c.now, a, b, b, a],
    },
  ]);
}

route("POST", "/v1/friends/requests", authed(async (c) => {
  const b = await body(c.req, 2000);
  // Protects the code space against enumeration.
  await limit(c, "lookup:" + c.user.id, 30, 3600, "Trop d'essais de codes. Réessaie dans une heure.");
  const code = normalizeCode(String(b.code ?? ""));
  if (code.length !== 8) throw new ApiError(400, "bad_code", "Un code Ardoise contient 8 caractères, par exemple K7P2-9QXM.");
  const me = String(c.user.id);
  const target = await c.db.one("SELECT id AS uid, display_name, class_name, avatar_color FROM users WHERE friend_code = ?", [code]);
  if (!target) throw new ApiError(404, "code_not_found", "Aucun compte avec ce code. Vérifie-le avec ton ami·e.");
  const other = String(target.uid);
  if (other === me) throw new ApiError(400, "self", "C'est ton propre code 🙂");

  const [x, y] = pair(me, other);
  const [fr, mine, theirs, counts] = await c.db.batch([
    { sql: "SELECT 1 FROM friendships WHERE user_a = ? AND user_b = ?", args: [x, y] },
    { sql: "SELECT * FROM friend_requests WHERE from_user = ? AND to_user = ?", args: [me, other] },
    { sql: "SELECT * FROM friend_requests WHERE from_user = ? AND to_user = ? AND status = 'pending'", args: [other, me] },
    {
      sql: `SELECT (SELECT COUNT(*) FROM friendships WHERE user_a = ? OR user_b = ?) AS friends,
                   (SELECT COUNT(*) FROM friend_requests WHERE from_user = ? AND status = 'pending') AS pending`,
      args: [me, me, me],
    },
  ], "read");
  if (fr.rows.length) throw new ApiError(409, "already_friends", `${target.display_name || "Cette personne"} est déjà dans tes amis.`);

  // They already asked me: adding their code simply accepts.
  if (theirs.rows.length) {
    await makeFriends(c, me, other);
    return json({ status: "accepted", friend: person(target) });
  }
  const existing = mine.rows[0];
  if (existing?.status === "pending") throw new ApiError(409, "already_pending", "Ta demande est déjà envoyée, attends sa réponse.");
  if (existing?.status === "declined" && Number(existing.responded_at) > c.now - LIMITS.declinedCooldown) {
    throw new ApiError(429, "recently_declined", "Tu ne peux pas renvoyer de demande à cette personne pour le moment.");
  }
  const n = counts.rows[0];
  if (Number(n.friends) >= LIMITS.maxFriends) throw new ApiError(409, "too_many_friends", "Tu as atteint le nombre maximum d'amis.");
  if (Number(n.pending) >= LIMITS.maxPendingOut) throw new ApiError(429, "too_many_pending", "Trop de demandes en attente. Annule-en quelques-unes.");

  const id = existing ? String(existing.id) : crypto.randomUUID();
  await c.db.exec(
    `INSERT INTO friend_requests (id, from_user, to_user, status, created_at) VALUES (?, ?, ?, 'pending', ?)
     ON CONFLICT (from_user, to_user) DO UPDATE SET status = 'pending', created_at = excluded.created_at, responded_at = NULL`,
    [id, me, other, c.now],
  );
  return json({ status: "pending", request: { id, created_at: c.now, to: person(target) } }, 201);
}));

async function incomingRequest(c: Ctx & { user: Row }, id: string) {
  const r = await c.db.one("SELECT * FROM friend_requests WHERE id = ? AND to_user = ? AND status = 'pending'", [id, c.user.id]);
  if (!r) throw new ApiError(404, "request_not_found", "Cette demande n'existe plus.");
  return r;
}

route("POST", "/v1/friends/requests/:id/accept", authed(async (c, p) => {
  const r = await incomingRequest(c, p.id);
  const [x, y] = pair(String(r.from_user), String(r.to_user));
  const count = await c.db.one("SELECT COUNT(*) AS n FROM friendships WHERE user_a = ? OR user_b = ?", [c.user.id, c.user.id]);
  if (Number(count?.n) >= LIMITS.maxFriends) throw new ApiError(409, "too_many_friends", "Tu as atteint le nombre maximum d'amis.");
  await makeFriends(c, x, y);
  return json({ status: "accepted" });
}));

route("POST", "/v1/friends/requests/:id/decline", authed(async (c, p) => {
  await incomingRequest(c, p.id);
  await c.db.exec("UPDATE friend_requests SET status = 'declined', responded_at = ? WHERE id = ?", [c.now, p.id]);
  return json({ status: "declined" });
}));

/** Cancels a request I sent. */
route("DELETE", "/v1/friends/requests/:id", authed(async (c, p) => {
  const rs = await c.db.exec("DELETE FROM friend_requests WHERE id = ? AND from_user = ? AND status = 'pending'", [p.id, c.user.id]);
  if (!rs.rowsAffected) throw new ApiError(404, "request_not_found", "Cette demande n'existe plus.");
  return json({ status: "cancelled" });
}));

route("DELETE", "/v1/friends/:id", authed(async (c, p) => {
  const me = String(c.user.id);
  const [x, y] = pair(me, p.id);
  const [del] = await c.db.batch([
    { sql: "DELETE FROM friendships WHERE user_a = ? AND user_b = ?", args: [x, y] },
    // Forget past requests so that both can send a fresh one later.
    { sql: "DELETE FROM friend_requests WHERE (from_user = ? AND to_user = ?) OR (from_user = ? AND to_user = ?)", args: [me, p.id, p.id, me] },
  ]);
  if (!del.rowsAffected) throw new ApiError(404, "friend_not_found", "Cette personne n'est pas dans tes amis.");
  return json({ status: "removed" });
}));

// ---------------------------------------------------------------------------
// Timetable share (read only by accepted friends, see GET /v1/friends)

route("PUT", "/v1/share", authed(async (c) => {
  const b = await body(c.req, LIMITS.sharePayload + 2000);
  const payload = typeof b.payload === "string" ? b.payload : "";
  const expires = Number(b.expires_at);
  if (!payload || payload.length > LIMITS.sharePayload) throw new ApiError(400, "bad_share", "Partage invalide.");
  if (!Number.isFinite(expires) || expires <= c.now || expires > c.now + 40 * 86400) {
    throw new ApiError(400, "bad_expiry", "Durée de partage invalide (40 jours maximum).");
  }
  await c.db.exec(
    `INSERT INTO shares (user_id, payload, expires_at, updated_at) VALUES (?, ?, ?, ?)
     ON CONFLICT (user_id) DO UPDATE SET payload = excluded.payload, expires_at = excluded.expires_at, updated_at = excluded.updated_at`,
    [c.user.id, payload, Math.floor(expires), c.now],
  );
  return json({ status: "shared", expires_at: Math.floor(expires) });
}));

route("DELETE", "/v1/share", authed(async (c) => {
  await c.db.exec("DELETE FROM shares WHERE user_id = ?", [c.user.id]);
  return json({ status: "stopped" });
}));

// ---------------------------------------------------------------------------
// Preferences (synchronised settings)

route("GET", "/v1/prefs", authed(async (c) => {
  const r = await c.db.one("SELECT data, updated_at FROM prefs WHERE user_id = ?", [c.user.id]);
  return json({ data: r ? JSON.parse(String(r.data)) : {}, updated_at: r ? Number(r.updated_at) : 0 });
}));

route("PUT", "/v1/prefs", authed(async (c) => {
  const b = await body(c.req, LIMITS.prefsPayload + 500);
  if (!b.data || typeof b.data !== "object" || Array.isArray(b.data)) throw new ApiError(400, "bad_prefs", "Préférences invalides.");
  const data = JSON.stringify(b.data);
  if (data.length > LIMITS.prefsPayload) throw new ApiError(413, "too_large", "Préférences trop volumineuses.");
  await c.db.exec(
    `INSERT INTO prefs (user_id, data, updated_at) VALUES (?, ?, ?)
     ON CONFLICT (user_id) DO UPDATE SET data = excluded.data, updated_at = excluded.updated_at`,
    [c.user.id, data, c.now],
  );
  return json({ updated_at: c.now });
}));

// ---------------------------------------------------------------------------
// Terms of use & privacy policy

const KINDS = ["cgu", "privacy"] as const;

/**
 * Latest version of each document, plus `required_version`: the most recent version
 * flagged as needing a new consent. An app whose accepted version is lower must ask again.
 */
route("GET", "/v1/legal", async (c) => {
  const rs = await c.db.exec(
    `SELECT d.*, (SELECT MAX(version) FROM legal_documents r WHERE r.kind = d.kind AND r.requires_consent = 1) AS required_version
     FROM legal_documents d
     WHERE d.version = (SELECT MAX(version) FROM legal_documents m WHERE m.kind = d.kind)`,
  );
  const docs: Record<string, unknown> = {};
  for (const r of rs.rows) {
    docs[String(r.kind)] = {
      version: Number(r.version),
      label: r.label,
      title: r.title,
      summary: r.summary,
      content: r.content,
      requires_consent: Number(r.requires_consent) === 1,
      required_version: Number(r.required_version ?? r.version),
      published_at: Number(r.published_at),
    };
  }
  return json({ documents: docs });
});

route("GET", "/v1/legal/consents", authed(async (c) => {
  const rs = await c.db.exec(
    "SELECT kind, version, accepted_at, recorded_at, app_version FROM consents WHERE user_id = ? ORDER BY accepted_at DESC, kind",
    [c.user.id],
  );
  return json({
    consents: rs.rows.map((r) => ({
      kind: r.kind, version: Number(r.version), accepted_at: Number(r.accepted_at),
      recorded_at: Number(r.recorded_at), app_version: r.app_version,
    })),
  });
}));

route("POST", "/v1/legal/consents", authed(async (c) => {
  const b = await body(c.req, 4000);
  const items = Array.isArray(b.items) ? b.items.slice(0, 10) : [];
  if (!items.length) throw new ApiError(400, "bad_consent", "Aucun document accepté.");
  const latest = await c.db.exec("SELECT kind, MAX(version) AS v FROM legal_documents GROUP BY kind");
  const max = new Map(latest.rows.map((r) => [String(r.kind), Number(r.v)]));
  const appVersion = cleanText(b.app_version, 20);
  const stmts: InStatement[] = [];
  for (const it of items as Record<string, unknown>[]) {
    const kind = String(it.kind);
    const version = Number(it.version);
    const at = Number(it.accepted_at);
    if (!(KINDS as readonly string[]).includes(kind) || !Number.isInteger(version) || version < 1) {
      throw new ApiError(400, "bad_consent", "Document inconnu.");
    }
    // A version that has not been published yet cannot be accepted (bundled v1 is allowed before the first publication).
    if (version > (max.get(kind) ?? 1)) throw new ApiError(400, "unknown_version", "Version de document inconnue.");
    const acceptedAt = Number.isFinite(at) && at > 1_600_000_000 && at <= c.now + 300 ? Math.floor(at) : c.now;
    stmts.push({
      sql: `INSERT OR IGNORE INTO consents (user_id, kind, version, accepted_at, recorded_at, app_version) VALUES (?, ?, ?, ?, ?, ?)`,
      args: [c.user.id, kind, version, acceptedAt, c.now, appVersion],
    });
  }
  await c.db.batch(stmts);
  return json({ status: "recorded" }, 201);
}));
