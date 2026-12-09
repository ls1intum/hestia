import type { ActivityBlock, PrepItem, WorkshopSession } from "./workshop-generator";

/** One item of the session prep checklist. `custom` items are the lecturer's own (editable). */
export interface SessionPrepItem {
  /** Stored in DraftState.completedTasks when ticked */
  taskId: string;
  text: string;
  custom: boolean;
  /** The id of a custom item (PrepItem.id) */
  itemId?: string;
}

const materialsOf = (block: ActivityBlock) =>
  Array.from(new Set([...(block.materials || []), ...(block.sections || []).flatMap(s => s.materials || [])]
    .map(m => String(m || "").trim())
    .filter(m => m && !/slide|folie/i.test(m))));

/**
 * The prep checklist of a session: what the timetable asks for (bringing the plan into
 * OpenSlides, each learning cycle's content, each block's materials), then the lecturer's own items.
 */
export function sessionPrepItems(session: WorkshopSession, custom: PrepItem[]): SessionPrepItem[] {
  const items: SessionPrepItem[] = [
    { taskId: "prep-openslides", text: "Ablauf in OpenSlides importieren", custom: false },
  ];
  session.blocks.forEach((block, i) => {
    const key = block.blockId || `block-${i}`;
    const label = block.phaseLabel || block.phase;
    if (block.phase === "LEARNING_CYCLE") {
      items.push({ taskId: `prep-content-${key}`, text: `Inhalt für „${label}“ vorbereiten`, custom: false });
    }
    const materials = materialsOf(block);
    if (materials.length > 0) {
      items.push({ taskId: `prep-material-${key}`, text: `Material für „${label}“ bereitlegen: ${materials.join(", ")}`, custom: false });
    }
  });
  return [
    ...items,
    ...custom.map(c => ({ taskId: `prep-custom-${c.id}`, text: c.text, custom: true, itemId: c.id })),
  ];
}

/** A new custom item with a unique id. */
export const newPrepItem = (text: string, now = Date.now()): PrepItem => ({
  id: `${now.toString(36)}${Math.random().toString(36).slice(2, 6)}`,
  text,
});
