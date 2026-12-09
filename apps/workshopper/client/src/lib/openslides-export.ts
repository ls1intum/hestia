import type { ActivityBlock, LearningGoalPlan, WorkshopInput, WorkshopSession } from "./workshop-generator";
import { blockContent, blockMethods, stripStepTime } from "./block-content";
import { blockLearningGoal } from "./block-goal";
import { phaseInfo } from "./phases";

/** One block of the session in the export, in timetable order. */
export interface ExportBlock {
  position: number;
  title: string;
  phase: string;
  phaseLabel: string;
  /** Minutes from the session start, and the block's length */
  startMinute: number;
  endMinute: number;
  start: string;
  end: string;
  duration: number;
  learningGoal: string | null;
  activities: string[];
  lecturerSteps: string[];
  participantSteps: string[];
  materials: string[];
}

/** The session as exported for OpenSlides (and anything else that reads JSON). */
export interface SessionExport {
  format: "hestia-workshopper-session";
  version: 1;
  title: string;
  exportedAt: string;
  plannedDuration: number;
  totalDuration: number;
  participants: number | null;
  learningGoals: string[];
  blocks: ExportBlock[];
}

/** "0:05" style clock time from the session start. */
export const clock = (minutes: number) => `${Math.floor(minutes / 60)}:${String(minutes % 60).padStart(2, "0")}`;

/** German names of the block phases, for the export. */
const PHASE_NAMES: Record<string, string> = {
  ARRIVE: "Ankommen", ACTIVATE: "Vorwissen aktivieren", LEARNING_CYCLE: "Lernzyklus", BREAK: "Pause",
  EVALUATE: "Verständnis prüfen", SUMMARY: "Zusammenfassung", BUFFER: "Puffer", CUSTOM: "Eigener Block",
};
export const phaseName = (phase: string) => PHASE_NAMES[phase] || phaseInfo(phase).label;

const isParticipantSection = (title: string) => /practice|activity|application|participants|teilnehm|üben/i.test(title);

/**
 * Splits a block's steps into what the lecturer does and what participants do. Learning cycles use
 * the block-content rules (explain part vs. activity); other blocks go by their section titles.
 */
function stepsOf(block: ActivityBlock, goals: string[]): { lecturer: string[]; participants: string[] } {
  const content = blockContent(block, goals);
  if (content.kind === "cycle") {
    return {
      lecturer: content.content.map(i => i.text).filter(Boolean),
      participants: content.activity.text ? [content.activity.text] : [],
    };
  }
  if (content.kind === "prompt") return { lecturer: [], participants: content.prompt.text ? [content.prompt.text] : [] };
  if (content.kind === "summary") {
    return {
      lecturer: content.takeaways.map(i => i.text).filter(Boolean),
      participants: content.activity.text ? [content.activity.text] : [],
    };
  }
  const lecturer: string[] = [];
  const participants: string[] = [];
  for (const section of block.sections || []) {
    const steps = (section.steps || []).map(stripStepTime).filter(Boolean);
    (isParticipantSection(section.title || "") || content.kind === "evaluate" ? participants : lecturer).push(...steps);
  }
  return { lecturer, participants };
}

const materialsOf = (block: ActivityBlock) =>
  Array.from(new Set([...(block.materials || []), ...(block.sections || []).flatMap(s => s.materials || [])]
    .map(m => String(m || "").trim()).filter(Boolean)));

/** Builds the export of a session: its blocks in order, with times, goal, steps and materials. */
export function buildSessionExport(session: WorkshopSession, meta: Partial<WorkshopInput>, goals: LearningGoalPlan[], now = new Date()): SessionExport {
  const goalTexts = goals.map(g => g.goal).filter(Boolean);
  let cursor = 0;
  const blocks = session.blocks.map((block, i): ExportBlock => {
    const start = cursor;
    cursor += block.duration || 0;
    const { lecturer, participants } = stepsOf(block, goalTexts);
    return {
      position: i + 1,
      title: block.phaseLabel || phaseName(block.phase),
      phase: block.phase,
      phaseLabel: phaseName(block.phase),
      startMinute: start,
      endMinute: cursor,
      start: clock(start),
      end: clock(cursor),
      duration: block.duration || 0,
      learningGoal: blockLearningGoal(block, session.blocks, goals)?.text ?? null,
      activities: blockMethods(block),
      lecturerSteps: lecturer,
      participantSteps: participants,
      materials: materialsOf(block),
    };
  });
  return {
    format: "hestia-workshopper-session",
    version: 1,
    title: session.title || meta.title || "Sitzung",
    exportedAt: now.toISOString(),
    plannedDuration: meta.duration || cursor,
    totalDuration: cursor,
    participants: meta.participants ?? null,
    learningGoals: goalTexts,
    blocks,
  };
}

const escapeHtml = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");

const htmlList = (heading: string, items: string[]) =>
  items.length === 0 ? "" : `<p><strong>${heading}</strong></p><ul>${items.map(i => `<li>${escapeHtml(i)}</li>`).join("")}</ul>`;

/** The text of an agenda item (OpenSlides shows topic texts as HTML). */
function agendaText(b: ExportBlock): string {
  return [
    `<p>${b.start}–${b.end} · ${b.duration} min · ${escapeHtml(b.phaseLabel)}</p>`,
    b.learningGoal ? `<p><strong>Lernziel:</strong> ${escapeHtml(b.learningGoal)}</p>` : "",
    b.activities.length ? `<p><strong>Aktivität:</strong> ${escapeHtml(b.activities.join(", "))}</p>` : "",
    htmlList("Du:", b.lecturerSteps),
    htmlList("Teilnehmende:", b.participantSteps),
    htmlList("Material:", b.materials),
  ].join("");
}

const csvCell = (value: string) => `"${value.replace(/"/g, '""')}"`;

/**
 * The blocks as an OpenSlides agenda import (Agenda → Import): one topic per block with the
 * columns OpenSlides 4 reads (title, text, agenda_duration, agenda_comment, agenda_type).
 * Breaks and buffers are marked internal, so they show only to the organisers.
 */
export function toOpenSlidesCsv(data: SessionExport): string {
  const header = ["title", "text", "agenda_duration", "agenda_comment", "agenda_type"];
  const rows = data.blocks.map(b => [
    b.title,
    agendaText(b),
    String(b.duration),
    `${b.start}–${b.end}`,
    b.phase === "BREAK" || b.phase === "BUFFER" ? "internal" : "common",
  ]);
  return [header, ...rows].map(r => r.map(csvCell).join(",")).join("\r\n") + "\r\n";
}

/** A file name from the session title: "Workshopper-OpenSlides-<title>.<ext>". */
export function exportFileName(title: string | undefined, ext: "json" | "csv"): string {
  const safe = (title || "Sitzung").replace(/[^\p{L}\p{N}]+/gu, "-").replace(/^-+|-+$/g, "").slice(0, 60) || "Sitzung";
  return `Workshopper-OpenSlides-${safe}.${ext}`;
}
