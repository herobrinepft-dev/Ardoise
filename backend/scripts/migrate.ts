// Applies the database migrations: TURSO_DATABASE_URL=... TURSO_AUTH_TOKEN=... npm run migrate
import { createClient } from "@libsql/client";
import { migrate } from "../src/migrations.ts";

const url = process.env.TURSO_DATABASE_URL;
if (!url) { console.error("TURSO_DATABASE_URL manquant"); process.exit(1); }
const db = createClient({ url, authToken: process.env.TURSO_AUTH_TOKEN });
const applied = await migrate(db);
console.log(applied.length ? `Migrations appliquées : ${applied.join(", ")}` : "Base déjà à jour.");
db.close();
