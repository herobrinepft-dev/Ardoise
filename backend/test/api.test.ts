import { test } from "node:test";
import assert from "node:assert/strict";
import { createClient } from "@libsql/client";
import { handle } from "../src/app.ts";
import { migrate } from "../src/migrations.ts";

async function setup() {
  const db = createClient({ url: ":memory:" });
  await migrate(db);
  let clock = 1_800_000_000;
  const call = async (method: string, path: string, token?: string, data?: unknown, ip = "1.2.3.4") => {
    const res = await handle(
      new Request("https://api.test" + path, {
        method,
        headers: { ...(token ? { authorization: "Bearer " + token } : {}), "content-type": "application/json" },
        body: data === undefined ? undefined : JSON.stringify(data),
      }),
      { db, now: () => clock, clientIp: ip },
    );
    return { status: res.status, body: (await res.json()) as any };
  };
  const register = async (name: string) => {
    const r = await call("POST", "/v1/register", undefined, { display_name: name, app_version: "1.6.0" });
    assert.equal(r.status, 201, JSON.stringify(r.body));
    return { token: r.body.token as string, user: r.body.user };
  };
  return { db, call, register, tick: (s: number) => (clock += s) };
}

test("migrations are idempotent", async () => {
  const db = createClient({ url: ":memory:" });
  assert.deepEqual(await migrate(db), [1]);
  assert.deepEqual(await migrate(db), []);
});

test("register, profile and code", async () => {
  const { call, register } = await setup();
  const a = await register("  Camille \n");
  assert.equal(a.user.display_name, "Camille");
  assert.match(a.user.friend_code, /^[2-9A-HJ-NP-Z]{4}-[2-9A-HJ-NP-Z]{4}$/);
  assert.ok(a.token.length >= 40);

  assert.equal((await call("GET", "/v1/me")).status, 401);
  assert.equal((await call("GET", "/v1/me", "x".repeat(43))).status, 401);
  const me = await call("GET", "/v1/me", a.token);
  assert.equal(me.body.user.id, a.user.id);

  const p = await call("PATCH", "/v1/me", a.token, { display_name: "Cam", class_name: "1G2", avatar_color: 3 });
  assert.equal(p.body.user.display_name, "Cam");
  assert.equal(p.body.user.class_name, "1G2");

  const c = await call("POST", "/v1/me/code", a.token);
  assert.notEqual(c.body.user.friend_code, a.user.friend_code);
});

test("friend request lifecycle", async () => {
  const { call, register } = await setup();
  const a = await register("Alice");
  const b = await register("Bob");

  assert.equal((await call("POST", "/v1/friends/requests", a.token, { code: a.user.friend_code })).body.error, "self");
  assert.equal((await call("POST", "/v1/friends/requests", a.token, { code: "ZZZZ-ZZZZ" })).status, 404);
  assert.equal((await call("POST", "/v1/friends/requests", a.token, { code: "abc" })).body.error, "bad_code");

  // Lower case and spaces are accepted.
  const code = b.user.friend_code.toLowerCase().replace("-", " ");
  const r = await call("POST", "/v1/friends/requests", a.token, { code });
  assert.equal(r.status, 201);
  assert.equal(r.body.status, "pending");
  assert.equal(r.body.request.to.display_name, "Bob");

  // No duplicate.
  assert.equal((await call("POST", "/v1/friends/requests", a.token, { code })).body.error, "already_pending");

  const fa = await call("GET", "/v1/friends", a.token);
  assert.equal(fa.body.outgoing.length, 1);
  const fb = await call("GET", "/v1/friends", b.token);
  assert.equal(fb.body.incoming.length, 1);
  assert.equal(fb.body.incoming[0].from.display_name, "Alice");

  // Only the recipient can accept.
  const rid = fb.body.incoming[0].id;
  assert.equal((await call("POST", `/v1/friends/requests/${rid}/accept`, a.token)).status, 404);
  assert.equal((await call("POST", `/v1/friends/requests/${rid}/accept`, b.token)).body.status, "accepted");

  const fa2 = await call("GET", "/v1/friends", a.token);
  assert.equal(fa2.body.friends.length, 1);
  assert.equal(fa2.body.friends[0].display_name, "Bob");
  assert.equal(fa2.body.outgoing.length, 0);
  assert.equal((await call("POST", "/v1/friends/requests", b.token, { code: a.user.friend_code })).body.error, "already_friends");

  // Remove, then both can ask again.
  assert.equal((await call("DELETE", `/v1/friends/${a.user.id}`, b.token)).body.status, "removed");
  assert.equal((await call("GET", "/v1/friends", a.token)).body.friends.length, 0);
  assert.equal((await call("DELETE", `/v1/friends/${a.user.id}`, b.token)).status, 404);
  assert.equal((await call("POST", "/v1/friends/requests", b.token, { code: a.user.friend_code })).status, 201);
});

test("crossed requests become a friendship", async () => {
  const { call, register } = await setup();
  const a = await register("A");
  const b = await register("B");
  await call("POST", "/v1/friends/requests", a.token, { code: b.user.friend_code });
  const r = await call("POST", "/v1/friends/requests", b.token, { code: a.user.friend_code });
  assert.equal(r.body.status, "accepted");
  const fa = await call("GET", "/v1/friends", a.token);
  assert.equal(fa.body.friends.length, 1);
  assert.equal(fa.body.outgoing.length, 0);
});

test("decline, cooldown and cancel", async () => {
  const { call, register, tick } = await setup();
  const a = await register("A");
  const b = await register("B");
  await call("POST", "/v1/friends/requests", a.token, { code: b.user.friend_code });
  const rid = (await call("GET", "/v1/friends", b.token)).body.incoming[0].id;
  assert.equal((await call("POST", `/v1/friends/requests/${rid}/decline`, b.token)).body.status, "declined");
  assert.equal((await call("GET", "/v1/friends", a.token)).body.outgoing.length, 0);
  assert.equal((await call("POST", "/v1/friends/requests", a.token, { code: b.user.friend_code })).body.error, "recently_declined");
  tick(8 * 86400);
  const again = await call("POST", "/v1/friends/requests", a.token, { code: b.user.friend_code });
  assert.equal(again.status, 201);
  assert.equal((await call("DELETE", `/v1/friends/requests/${again.body.request.id}`, b.token)).status, 404);
  assert.equal((await call("DELETE", `/v1/friends/requests/${again.body.request.id}`, a.token)).body.status, "cancelled");
  assert.equal((await call("GET", "/v1/friends", b.token)).body.incoming.length, 0);
});

test("timetable share is visible to friends only, until it expires", async () => {
  const { call, register, tick } = await setup();
  const a = await register("A");
  const b = await register("B");
  const c = await register("C");
  const now = 1_800_000_000;
  assert.equal((await call("PUT", "/v1/share", a.token, { payload: "[]", expires_at: now + 50 * 86400 })).body.error, "bad_expiry");
  assert.equal((await call("PUT", "/v1/share", a.token, { payload: '["x"]', expires_at: now + 86400 })).body.status, "shared");
  await call("POST", "/v1/friends/requests", a.token, { code: b.user.friend_code });
  await call("POST", "/v1/friends/requests", b.token, { code: a.user.friend_code });
  const fb = await call("GET", "/v1/friends", b.token);
  assert.equal(fb.body.friends[0].share.payload, '["x"]');
  // C is not a friend: sees nothing.
  assert.equal((await call("GET", "/v1/friends", c.token)).body.friends.length, 0);
  tick(2 * 86400);
  assert.equal((await call("GET", "/v1/friends", b.token)).body.friends[0].share, null);
});

test("preferences", async () => {
  const { call, register } = await setup();
  const a = await register("A");
  assert.deepEqual((await call("GET", "/v1/prefs", a.token)).body.data, {});
  await call("PUT", "/v1/prefs", a.token, { data: { accent: 3, festive: "AUTO" } });
  assert.deepEqual((await call("GET", "/v1/prefs", a.token)).body.data, { accent: 3, festive: "AUTO" });
  assert.equal((await call("PUT", "/v1/prefs", a.token, { data: [1] })).status, 400);
});

test("legal documents and consent history", async () => {
  const { db, call, register } = await setup();
  const a = await register("A");
  assert.deepEqual((await call("GET", "/v1/legal")).body.documents, {});
  // Bundled version 1 can be accepted before the first publication.
  assert.equal((await call("POST", "/v1/legal/consents", a.token, { items: [{ kind: "cgu", version: 1 }, { kind: "privacy", version: 1 }] })).status, 201);
  assert.equal((await call("POST", "/v1/legal/consents", a.token, { items: [{ kind: "cgu", version: 2 }] })).body.error, "unknown_version");
  assert.equal((await call("POST", "/v1/legal/consents", a.token, { items: [{ kind: "x", version: 1 }] })).body.error, "bad_consent");

  const ins = "INSERT INTO legal_documents (kind, version, label, title, content, requires_consent, published_at) VALUES (?, ?, ?, ?, ?, ?, ?)";
  await db.execute({ sql: ins, args: ["cgu", 1, "1.0", "CGU", "texte", 1, 1] });
  await db.execute({ sql: ins, args: ["cgu", 2, "2.0", "CGU", "texte 2", 1, 2] });
  await db.execute({ sql: ins, args: ["cgu", 3, "2.1", "CGU", "coquille", 0, 3] });
  const legal = (await call("GET", "/v1/legal")).body.documents;
  assert.equal(legal.cgu.version, 3);
  assert.equal(legal.cgu.required_version, 2); // 2.1 does not need a new consent, 2.0 does

  await call("POST", "/v1/legal/consents", a.token, { items: [{ kind: "cgu", version: 2, accepted_at: 1_799_999_000 }] });
  await call("POST", "/v1/legal/consents", a.token, { items: [{ kind: "cgu", version: 2 }] }); // duplicate ignored
  const h = (await call("GET", "/v1/legal/consents", a.token)).body.consents;
  assert.equal(h.length, 3);
  assert.equal(h.find((x: any) => x.version === 2).accepted_at, 1_799_999_000);
});

test("account deletion removes everything", async () => {
  const { db, call, register } = await setup();
  const a = await register("A");
  const b = await register("B");
  await call("POST", "/v1/friends/requests", a.token, { code: b.user.friend_code });
  await call("POST", "/v1/friends/requests", b.token, { code: a.user.friend_code });
  await call("PUT", "/v1/prefs", a.token, { data: { x: 1 } });
  await call("POST", "/v1/legal/consents", a.token, { items: [{ kind: "cgu", version: 1 }] });
  assert.equal((await call("DELETE", "/v1/me", a.token)).body.deleted, true);
  assert.equal((await call("GET", "/v1/me", a.token)).status, 401);
  assert.equal((await call("GET", "/v1/friends", b.token)).body.friends.length, 0);
  for (const t of ["friendships", "friend_requests", "prefs", "consents"]) {
    assert.equal(Number((await db.execute(`SELECT COUNT(*) AS n FROM ${t}`)).rows[0].n), 0, t);
  }
});

test("rate limits", async () => {
  const { call, register } = await setup();
  for (let i = 0; i < 10; i++) await register("u" + i);
  const r = await call("POST", "/v1/register", undefined, {});
  assert.equal(r.status, 429);
  assert.equal((await call("POST", "/v1/register", undefined, {}, "5.6.7.8")).status, 201);

  const { call: call2, register: register2 } = await setup();
  const a = await register2("A");
  let last = 0;
  for (let i = 0; i < 31; i++) last = (await call2("POST", "/v1/friends/requests", a.token, { code: "ZZZZ-ZZZ" + "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"[i] })).status;
  assert.equal(last, 429);
});

test("errors are clean JSON", async () => {
  const { call } = await setup();
  const r = await call("GET", "/v1/nope");
  assert.equal(r.status, 404);
  assert.equal(r.body.error, "not_found");
  const bad = await handle(new Request("https://api.test/v1/register", { method: "POST", body: "{oops" }), { db: createClient({ url: ":memory:" }) });
  assert.equal(bad.status, 400);
});
