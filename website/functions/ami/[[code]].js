// Friend invitation page: https://<site>/ami/K7P2-9QXM
//
// With Ardoise installed, Android opens the app directly (verified App Link, see
// /.well-known/assetlinks.json). Otherwise this page shows the code, a button that tries to
// open the app, and how to install it. Nothing is looked up or stored: the page only knows
// the code that is in the link, never who shared it.

const RELEASES = "https://github.com/herobrinepft-dev/Ardoise/releases/latest";
// Same alphabet as the app (no 0/O, 1/I to avoid mix-ups).
const CODE = /^([2-9A-HJ-NP-Z]{4})-?([2-9A-HJ-NP-Z]{4})$/;

const esc = (s) => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

export function onRequest({ request, params }) {
  const raw = [].concat(params.code || []).join("/").toUpperCase();
  const m = CODE.exec(raw);
  const origin = new URL(request.url).origin;
  if (!m) return Response.redirect(origin + "/", 302);
  const code = `${m[1]}-${m[2]}`;
  if (raw !== code) return Response.redirect(`${origin}/ami/${code}`, 301);

  const link = `${origin}/ami/${code}`;
  const intent = `intent://ami/${code}#Intent;scheme=ardoise;package=fr.ardoise.app;S.browser_fallback_url=${encodeURIComponent(link + "?app=absente")};end`;
  const html = `<!DOCTYPE html>
<html lang="fr">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Rejoins-moi sur Ardoise 👋</title>
  <meta name="description" content="Ajoute-moi en ami sur Ardoise avec le code ${code} : comparons nos emplois du temps et nos cours en commun.">
  <meta name="robots" content="noindex">
  <meta property="og:title" content="Rejoins-moi sur Ardoise 👋">
  <meta property="og:description" content="Mon code d'ami : ${code}. Touche le lien pour m'ajouter.">
  <meta property="og:image" content="${origin}/img/invite.png">
  <meta property="og:url" content="${link}">
  <meta property="og:type" content="website">
  <meta name="twitter:card" content="summary_large_image">
  <meta name="theme-color" content="#0b1020">
  <link rel="icon" href="/favicon.svg" type="image/svg+xml">
  <link rel="stylesheet" href="/style.css">
  <style>
    .invite { min-height: 100vh; display: grid; place-items: center; padding: 30px 18px; position: relative; overflow: hidden; }
    .box { width: 100%; max-width: 460px; text-align: center; padding: 34px 26px; border-radius: 34px; background: var(--card); border: 1px solid var(--card-b); backdrop-filter: blur(20px); -webkit-backdrop-filter: blur(20px); }
    .wave { font-size: 54px; animation: wave 2.2s ease-in-out infinite; display: inline-block; transform-origin: 70% 70%; }
    @keyframes wave { 0%, 60%, 100% { transform: rotate(0); } 10%, 30% { transform: rotate(14deg); } 20%, 40% { transform: rotate(-8deg); } }
    .code { font: 800 38px/1 ui-monospace, "SF Mono", Menlo, Consolas, monospace; letter-spacing: 4px; margin: 18px 0 6px; padding: 18px; border-radius: 20px; background: rgba(99,102,241,.14); border: 1px dashed rgba(129,140,248,.6); cursor: pointer; user-select: all; }
    .hint { color: var(--muted); font-size: 14px; min-height: 20px; }
    .box .btn { width: 100%; justify-content: center; margin-top: 12px; }
    .how { text-align: left; color: var(--muted); font-size: 15px; margin: 22px 0 0; padding-left: 20px; }
    .how li { margin: 6px 0; }
    .note { margin-top: 22px; font-size: 13px; color: var(--muted); }
    .missing { display: none; margin-top: 16px; padding: 12px 14px; border-radius: 16px; background: rgba(245,158,11,.14); font-size: 14px; }
  </style>
</head>
<body>
<main class="invite">
  <div class="blob a"></div><div class="blob b"></div><div class="blob c"></div>
  <div class="box">
    <div class="wave">👋</div>
    <h1 style="font-size: clamp(30px, 8vw, 40px); margin: 10px 0 8px;">Rejoins-moi sur <span class="grad">Ardoise</span></h1>
    <p style="color: var(--muted); margin: 0;">Ajoute-moi en ami pour comparer nos emplois du temps et voir nos cours en commun.</p>
    <div class="code" id="code" title="Toucher pour copier">${esc(code)}</div>
    <div class="hint" id="hint">Mon code d'ami · touche-le pour le copier</div>
    <a class="btn" id="open" href="${esc(intent)}">Ouvrir dans Ardoise</a>
    <a class="btn ghost" href="${RELEASES}">⬇️ Je n'ai pas encore Ardoise</a>
    <div class="missing" id="missing">Ardoise n'a pas l'air d'être installée sur ce téléphone. Télécharge-la, puis reviens sur ce lien : ton ami sera ajouté en un appui.</div>
    <ol class="how">
      <li>Installe <b>Ardoise</b> (Android 8 ou plus récent).</li>
      <li>Reviens sur ce lien, ou ouvre <b>Mes potes › Ajouter</b> et colle le code.</li>
      <li>Accepte la demande : c'est fait ✨</li>
    </ol>
    <p class="note">Ardoise est une application gratuite et non officielle pour École Directe. <a href="/">Découvrir Ardoise</a></p>
  </div>
</main>
<script>
  const code = document.getElementById("code"), hint = document.getElementById("hint");
  code.addEventListener("click", async () => {
    try { await navigator.clipboard.writeText(code.textContent.trim()); hint.textContent = "Code copié ✅"; }
    catch (e) { hint.textContent = "Sélectionne le code pour le copier"; }
  });
  if (location.search.includes("app=absente")) document.getElementById("missing").style.display = "block";
  // Not on Android: the intent link would do nothing, open the app scheme is pointless too.
  if (!/Android/i.test(navigator.userAgent)) {
    const open = document.getElementById("open");
    open.textContent = "Ouvre ce lien sur ton téléphone Android";
    open.removeAttribute("href"); open.style.opacity = ".6"; open.style.pointerEvents = "none";
  }
</script>
</body>
</html>`;
  return new Response(html, {
    headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "public, max-age=300" },
  });
}
