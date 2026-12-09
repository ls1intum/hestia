import type { Dictionary } from "./de.ts";
import { commonEn } from "./sections/common.ts";
import { goalsEn } from "./sections/goals.ts";
import { coursesEn } from "./sections/courses.ts";
import { extractionEn } from "./sections/extraction.ts";
import { treeEn } from "./sections/tree.ts";
import { mapEn } from "./sections/map.ts";
import { intakeEn } from "./sections/intake.ts";

/** English dictionary. Typed as `Dictionary`, so a missing or extra key fails the type check. */
export const en: Dictionary = {
  common: commonEn,
  goals: goalsEn,
  courses: coursesEn,
  extraction: extractionEn,
  tree: treeEn,
  map: mapEn,
  intake: intakeEn,
};
