import type { ExtractionStatus } from "../api/client.ts";
import { getT } from "../i18n/index.ts";

export type ExtractionPhase = NonNullable<ExtractionStatus["phase"]>;

const PHASE_ORDER: ExtractionPhase[] = ["DESCRIBING_FIGURES", "EXTRACTING", "PERSISTING", "SYNTHESIZING"];

/**
 * `label` is the full wording used in the modal's phase list; `short` is for the courses-list row,
 * whose status column is only 7rem wide and also has to fit the percentage. Both are getters, so
 * they follow the current language.
 */
export const EXTRACTION_PHASES: { key: ExtractionPhase; label: string; short: string }[] = PHASE_ORDER.map(
  (key) => ({
    key,
    get label() {
      return getT().courses.phases[key].label;
    },
    get short() {
      return getT().courses.phases[key].short;
    },
  }),
);

export function extractionPhaseLabel(phase?: ExtractionPhase): string {
  return EXTRACTION_PHASES.find((item) => item.key === phase)?.label ?? getT().courses.phaseStarting.label;
}

export function extractionPhaseShortLabel(phase?: ExtractionPhase): string {
  return EXTRACTION_PHASES.find((item) => item.key === phase)?.short ?? getT().courses.phaseStarting.short;
}
