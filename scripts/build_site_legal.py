"""Builds website/cgu.html and website/confidentialite.html from the in-app legal documents."""
import pathlib, re, markdown

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/assets/legal"
OUT = ROOT / "website"
PAGE = """<!DOCTYPE html>
<html lang="fr">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{title} — Ardoise</title>
  <meta name="description" content="{title} de l'application Ardoise.">
  <link rel="icon" href="/favicon.svg" type="image/svg+xml">
  <link rel="stylesheet" href="/style.css">
</head>
<body>
<header class="top"><div class="wrap">
  <a class="logo" href="/">← Ardoise</a>
  <a class="btn small" style="margin-left:auto" href="https://github.com/herobrinepft-dev/Ardoise/releases/latest">Télécharger</a>
</div></header>
<main class="doc">
{body}
<p style="margin-top:40px"><a href="/">Retour à l'accueil</a></p>
</main>
</body>
</html>
"""

for name, out in [("cgu.md", "cgu.html"), ("privacy.md", "confidentialite.html")]:
    text = (SRC / name).read_text(encoding="utf-8")
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S).strip()
    title = re.search(r"^# (.+)$", text, re.M).group(1).strip()
    body = markdown.markdown(text, extensions=["tables"])
    (OUT / out).write_text(PAGE.format(title=title, body=body), encoding="utf-8")
    print("wrote", out)
