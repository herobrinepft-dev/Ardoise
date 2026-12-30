// AltStore / SideStore source for the iPhone version of Ardoise.
// The IPA is built by GitHub Actions and attached to every release (unsigned: AltStore and
// SideStore sign it on the phone with the user's own Apple ID). Size and date come from the
// latest GitHub release; the version must match the IPA's CFBundleShortVersionString.
const REPO = "herobrinepft-dev/Ardoise";
const IOS_VERSION = "1.3.0";
const IOS_BUILD = "4";
const SITE = "https://ardoise-eleve.pages.dev";

export async function onRequestGet({ request }) {
  let size = 0, date = "2026-12-30T00:00:00Z", url = `https://github.com/${REPO}/releases/latest/download/Ardoise.ipa`;
  try {
    const r = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`, {
      headers: { "User-Agent": "ardoise-site", Accept: "application/vnd.github+json" },
      cf: { cacheTtl: 900, cacheEverything: true },
    });
    if (r.ok) {
      const rel = await r.json();
      const ipa = (rel.assets || []).find((a) => a.name.endsWith(".ipa"));
      if (ipa) { size = ipa.size; date = ipa.updated_at; url = ipa.browser_download_url; }
    }
  } catch (_) { /* fall back to the "latest" link */ }

  const source = {
    name: "Ardoise",
    identifier: "fr.ardoise.source",
    subtitle: "Ta vie scolaire, en plus simple.",
    description: "Application gratuite et non officielle pour École Directe.",
    iconURL: `${SITE}/img/ios-icon.png`,
    website: SITE,
    tintColor: "#6366F1",
    apps: [{
      name: "Ardoise",
      bundleIdentifier: "fr.ardoise.app",
      developerName: "Ardoise",
      subtitle: "Application non officielle pour École Directe",
      localizedDescription: "Notes, devoirs, emploi du temps et messagerie d'École Directe dans une interface simple. Version iPhone en préparation : elle a moins de fonctionnalités que la version Android.",
      iconURL: `${SITE}/img/ios-icon.png`,
      tintColor: "#6366F1",
      category: "education",
      versions: [{ version: IOS_VERSION, buildVersion: IOS_BUILD, date, downloadURL: url, size, minOSVersion: "17.0",
        localizedDescription: "Version de test pour iPhone." }],
      appPermissions: { entitlements: [], privacy: {} },
    }],
    news: [],
  };
  return new Response(JSON.stringify(source, null, 2), {
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Access-Control-Allow-Origin": "*",
      "Cache-Control": "public, max-age=900",
    },
  });
}
