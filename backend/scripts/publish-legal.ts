// Publishes the terms (CGU) and privacy policy from app/src/main/assets/legal/*.md.
// Each file starts with a header comment:  <!-- version: 2 | label: 2.0 | consent: yes | summary: ... -->
// "consent: yes" means users who accepted an older version must accept again.
//   TURSO_DATABASE_URL=... TURSO_AUTH_TOKEN=... npm run publish-legal
import { createClient } from "@libsql/client";
import { readFileSync } from "node:fs";
import { migrate } from "../src/migrations.ts";
import { parseLegalText as parseLegal } from "./legal-parse.ts";

const url = process.env.TURSO_DATABASE_URL;
if (!url) { console.error("TURSO_DATABASE_URL manquant"); process.exit(1); }
const db = createClient({ url, authToken: process.env.TURSO_AUTH_TOKEN });
await migrate(db);

for (const kind of ["cgu", "privacy"]) {
  const doc = parseLegal(readFileSync(new URL(`../../app/src/main/assets/legal/${kind}.md`, import.meta.url), "utf8"));
  const existing = await db.execute({ sql: "SELECT content FROM legal_documents WHERE kind = ? AND version = ?", args: [kind, doc.version] });
  if (existing.rows.length) {
    if (existing.rows[0].content !== doc.content) console.warn(`⚠ ${kind} v${doc.version} existe déjà avec un autre texte : augmente le numéro de version.`);
    else console.log(`${kind} v${doc.version} déjà publiée.`);
    continue;
  }
  await db.execute({
    sql: `INSERT INTO legal_documents (kind, version, label, title, summary, content, requires_consent, published_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    args: [kind, doc.version, doc.label, doc.title, doc.summary, doc.content, doc.consent ? 1 : 0, Math.floor(Date.now() / 1000)],
  });
  console.log(`Publié : ${kind} v${doc.version} (${doc.consent ? "nouvel accord requis" : "sans nouvel accord"})`);
}
db.close();
