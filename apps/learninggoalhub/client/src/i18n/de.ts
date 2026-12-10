import { commonDe } from "./sections/common.ts";
import { goalsDe } from "./sections/goals.ts";
import { coursesDe } from "./sections/courses.ts";
import { extractionDe } from "./sections/extraction.ts";
import { treeDe } from "./sections/tree.ts";
import { mapDe } from "./sections/map.ts";
import { intakeDe } from "./sections/intake.ts";

/**
 * German dictionary, the source of the translation shape (German is the default language).
 * Each part of the client keeps its texts in `sections/`, with the English next to the German:
 * common (shell, buttons, App), goals (tier, Bloom, SOLO and kind names), courses (course list,
 * course page, course dialogs, documents), extraction (progress modal, skill review), tree (topic
 * table), map (topic map, search), intake (intake page, privacy dialogs, feedback admin).
 */
export const de = {
  common: commonDe,
  goals: goalsDe,
  courses: coursesDe,
  extraction: extractionDe,
  tree: treeDe,
  map: mapDe,
  intake: intakeDe,
};

/** The translation shape every language dictionary must satisfy. */
export type Dictionary = typeof de;
