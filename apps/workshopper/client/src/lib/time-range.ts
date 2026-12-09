// ── Session time range (from–to) ──────────────────────────────────────

/** Minutes of a "HH:mm" time, or null if it is not one. */
export function minutesOfDay(time: string | undefined): number | null {
  const m = /^(\d{1,2}):(\d{2})$/.exec((time ?? "").trim());
  if (!m) return null;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (h > 23 || min > 59) return null;
  return h * 60 + min;
}

/** The minutes from start to end (both "HH:mm"); null unless end is after start on the same day. */
export function rangeMinutes(start: string | undefined, end: string | undefined): number | null {
  const s = minutesOfDay(start);
  const e = minutesOfDay(end);
  if (s === null || e === null || e <= s) return null;
  return e - s;
}

/** "HH:mm" of start plus minutes, or null when it passes midnight or start is no time. */
export function addMinutes(start: string | undefined, minutes: number): string | null {
  const s = minutesOfDay(start);
  if (s === null || !Number.isFinite(minutes) || minutes <= 0) return null;
  const e = s + Math.round(minutes);
  if (e >= 24 * 60) return null;
  return `${String(Math.floor(e / 60)).padStart(2, "0")}:${String(e % 60).padStart(2, "0")}`;
}
