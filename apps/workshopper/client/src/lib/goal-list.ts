// ── Pasting several learning goals at once ────────────────────────────

/** Leading list markers: bullets, "1.", "1)", "(1)", "a)", "a.", "LG 1:" */
const MARKER = /^\s*(?:[-–—•*·▪◦►‣+]+|\(?\d{1,3}[.)](?=\s)|\(?[a-zA-Z][.)](?=\s)|LG\s*\d+\s*[:.)-])\s*/;

/** A heading line such as "Lernziele:" or "Die Teilnehmenden können:" is no goal. */
const HEADING = /:\s*$/;

/**
 * Splits pasted text into learning goals: one per line, list markers removed, empty lines and
 * headings ("Lernziele:") skipped, duplicates dropped.
 */
export function parseGoalList(text: string): string[] {
  const goals: string[] = [];
  const seen = new Set<string>();
  for (const rawLine of text.split(/\r?\n/)) {
    let line = rawLine.trim();
    if (!line) continue;
    // Repeat once for combined markers like "- 1. …"
    line = line.replace(MARKER, "").replace(MARKER, "").trim();
    if (!line || HEADING.test(line)) continue;
    const key = line.toLowerCase().replace(/\s+/g, " ");
    if (seen.has(key)) continue;
    seen.add(key);
    goals.push(line);
  }
  return goals;
}
