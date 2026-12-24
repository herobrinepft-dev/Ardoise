/** Reads the "<!-- version: 2 | label: 2.0 | consent: yes | summary: … -->" header of a legal document. */
export function parseLegalText(text: string) {
  const m = text.match(/^<!--(.*?)-->\s*/s);
  if (!m) throw new Error("en-tête <!-- version: … --> manquant");
  const meta: Record<string, string> = {};
  for (const part of m[1].split("|")) {
    const i = part.indexOf(":");
    if (i > 0) meta[part.slice(0, i).trim()] = part.slice(i + 1).trim();
  }
  const content = text.slice(m[0].length).trim();
  const title = content.match(/^#\s+(.+)$/m)?.[1]?.trim() ?? "";
  return { version: Number(meta.version), label: meta.label ?? meta.version, consent: meta.consent !== "no", summary: meta.summary ?? "", title, content };
}
