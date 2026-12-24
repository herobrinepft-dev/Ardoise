// HTTPS relay for the Ardoise AI assistant.
//
// The app talks to https://<site>/ai/v1/... and this function forwards the request to the
// self-hosted llama.cpp server (OpenAI-compatible API), which only speaks plain HTTP.
// Only the two endpoints the app needs are allowed, nothing is logged or stored, and
// answers are streamed back as they come (Server-Sent Events).

// Cloudflare refuses to fetch a bare IP address (error 1003): a hostname that resolves to it is used.
const DEFAULT_UPSTREAM = "http://38-247-187-124.sslip.io:18080";
const ALLOWED = { "v1/models": ["GET"], "v1/chat/completions": ["POST"] };
const MAX_BODY = 256 * 1024; // a conversation with context fits largely under this

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Accept",
  "Access-Control-Max-Age": "86400",
};

function error(status, message) {
  return new Response(JSON.stringify({ error: { message } }), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...cors },
  });
}

export async function onRequest({ request, params, env }) {
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });

  const path = [].concat(params.path || []).join("/");
  const methods = ALLOWED[path];
  if (!methods) return error(404, "Adresse inconnue.");
  if (!methods.includes(request.method)) return error(405, "Méthode non autorisée.");

  let body;
  if (request.method === "POST") {
    if (!(request.headers.get("Content-Type") || "").includes("application/json")) return error(415, "JSON attendu.");
    body = await request.arrayBuffer();
    if (body.byteLength > MAX_BODY) return error(413, "Message trop long.");
  }

  const upstream = (env.AI_UPSTREAM || DEFAULT_UPSTREAM).replace(/\/+$/, "");
  let res;
  try {
    res = await fetch(`${upstream}/${path}`, {
      method: request.method,
      // Only what the AI server needs: no cookies, no client IP, no other headers.
      headers: { "Content-Type": "application/json", Accept: request.headers.get("Accept") || "application/json" },
      body,
    });
  } catch (e) {
    return error(502, "Le serveur d'IA ne répond pas pour le moment.");
  }

  const headers = new Headers(cors);
  headers.set("Content-Type", res.headers.get("Content-Type") || "application/json");
  headers.set("Cache-Control", "no-store");
  headers.set("X-Accel-Buffering", "no");
  return new Response(res.body, { status: res.status, headers });
}
