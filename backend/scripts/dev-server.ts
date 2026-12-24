// Local development server: same API code, local libSQL file instead of Turso.
//   node scripts/dev-server.ts [port]     (database: backend/local.db, not committed)
import { createServer } from "node:http";
import { createClient } from "@libsql/client";
import { handle } from "../src/app.ts";
import { migrate } from "../src/migrations.ts";
import { readFileSync } from "node:fs";
import { parseLegalText } from "./legal-parse.ts";

const port = Number(process.argv[2] ?? 8787);
const db = createClient({ url: process.env.TURSO_DATABASE_URL ?? "file:local.db", authToken: process.env.TURSO_AUTH_TOKEN });
await migrate(db);
// Publish the bundled legal documents if the local database has none.
for (const kind of ["cgu", "privacy"]) {
  const has = await db.execute({ sql: "SELECT 1 FROM legal_documents WHERE kind = ?", args: [kind] });
  if (has.rows.length) continue;
  const d = parseLegalText(readFileSync(new URL(`../../app/src/main/assets/legal/${kind}.md`, import.meta.url), "utf8"));
  await db.execute({
    sql: "INSERT INTO legal_documents (kind, version, label, title, summary, content, requires_consent, published_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
    args: [kind, d.version, d.label, d.title, d.summary, d.content, d.consent ? 1 : 0, Math.floor(Date.now() / 1000)],
  });
}

createServer(async (req, res) => {
  const chunks: Buffer[] = [];
  for await (const c of req) chunks.push(c as Buffer);
  const body = chunks.length ? Buffer.concat(chunks) : undefined;
  const request = new Request(`http://localhost:${port}${req.url}`, {
    method: req.method, headers: req.headers as Record<string, string>,
    body: req.method === "GET" || req.method === "HEAD" ? undefined : body,
  });
  const response = await handle(request, { db, clientIp: req.socket.remoteAddress ?? "" });
  console.log(new Date().toISOString().slice(11, 19), req.method, req.url, response.status);
  res.writeHead(response.status, Object.fromEntries(response.headers));
  res.end(Buffer.from(await response.arrayBuffer()));
}).listen(port, () => console.log(`Ardoise API locale sur http://localhost:${port}`));
