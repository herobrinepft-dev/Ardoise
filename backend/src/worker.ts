import { createClient } from "@libsql/client/web";
import { handle } from "./app.ts";
import { migrate } from "./migrations.ts";

export interface Env {
  /** libsql://<base>-<organisation>.turso.io — set in wrangler.toml or as a secret. */
  TURSO_DATABASE_URL: string;
  /** Turso database token: a Worker secret (`wrangler secret put TURSO_AUTH_TOKEN`), never in the app. */
  TURSO_AUTH_TOKEN: string;
}

// Migrations run once per Worker instance, on its first request.
let ready: Promise<unknown> | null = null;

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (!env.TURSO_DATABASE_URL || !env.TURSO_AUTH_TOKEN) {
      return new Response(JSON.stringify({ error: "not_configured", message: "Serveur Ardoise non configuré." }), {
        status: 503, headers: { "content-type": "application/json" },
      });
    }
    if (new URL(request.url).protocol !== "https:" && !request.url.startsWith("http://localhost")) {
      return new Response("HTTPS requis", { status: 400 });
    }
    const db = createClient({ url: env.TURSO_DATABASE_URL, authToken: env.TURSO_AUTH_TOKEN });
    try {
      ready ??= migrate(db).catch((e) => { ready = null; throw e; });
      await ready;
      return await handle(request, { db, clientIp: request.headers.get("cf-connecting-ip") ?? "" });
    } catch (e) {
      console.error("startup error", (e as Error)?.message);
      return new Response(JSON.stringify({ error: "unavailable", message: "Base de données momentanément indisponible." }), {
        status: 503, headers: { "content-type": "application/json", "retry-after": "5" },
      });
    } finally {
      db.close();
    }
  },
};
