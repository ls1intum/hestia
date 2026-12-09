import type { ActivityBlock, LearningGoalPlan } from "./workshop-generator";
import type { ActivityMode } from "./constants";
import { defaultEvaluateMappings, QUICK_CHECK, isCheckFormat } from "./activity-taxonomy";
import { getT, type Dictionary } from "@/i18n";

/**
 * Everything the client knows about a block phase, in one place. To add a phase, add an entry
 * here (and its handling on the server, see docs/EXTENDING.md); the timetable, Final Review,
 * the Add Block menu and the slide workstation all read this table.
 */
export interface PhaseInfo {
  /** Default title of a block of this phase, in the UI language */
  readonly label: string;
  emoji: string;
  /** Colour family of the block (MODE_COLORS in constants.ts) */
  mode: ActivityMode;
  /** Drawn as a smaller row on the Final Review timeline */
  compact: boolean;
  /** Has details to show when the block is expanded (timetable, Final Review) */
  expandable: boolean;
  /** Slides are generated for it in the Preparation step */
  hasSlides: boolean;
  /**
   * Builds a block of this phase added by hand in the timetable. Each template mirrors the
   * shape of a generated block (sections, step prefixes), so the row renders like a generated one.
   * Phases without a template are not offered in the Add Block menu.
   */
  template?: (goals: LearningGoalPlan[], selectedActivities: string[]) => ActivityBlock;
}

const emptyBlock = (phase: string, phaseLabel: string, duration: number): ActivityBlock => ({
  phase,
  phaseLabel,
  goalTag: "",
  objective: "",
  description: "",
  methods: [],
  materials: [],
  duration,
});

/** A block with one section holding the given steps; the section lasts as long as the block. */
const oneSection = (phase: string, label: string, duration: number, title: string, steps: string[]): ActivityBlock => ({
  ...emptyBlock(phase, label, duration),
  sections: [{ title, duration, steps, methods: [], materials: [] }],
});

/** The displayed name of a phase in the current language (block titles of new blocks too). */
const phaseLabel = (phase: keyof Dictionary["app"]["phases"]) => getT().app.phases[phase];
const tpl = () => getT().app.templates;

/**
 * One table entry; `label` is read at use time so it follows the UI language. Section titles and
 * the step prefixes ("Prompt:", "Activity:", "Goal 1 -") stay English: the timetable parses them.
 */
const entry = (phase: keyof Dictionary["app"]["phases"], info: Omit<PhaseInfo, "label">): PhaseInfo =>
  Object.defineProperty({ ...info }, "label", { get: () => phaseLabel(phase), enumerable: true }) as PhaseInfo;

export const PHASES: Record<string, PhaseInfo> = {
  ARRIVE: entry("ARRIVE", {
    emoji: "👋", mode: "setup", compact: true, expandable: true, hasSlides: true,
    template: () => oneSection("ARRIVE", phaseLabel("ARRIVE"), 5, "Welcome", [`5 min - ${tpl().welcomeStep}`]),
  }),
  ACTIVATE: entry("ACTIVATE", {
    emoji: "💡", mode: "practice", compact: false, expandable: true, hasSlides: true,
    template: () => oneSection("ACTIVATE", phaseLabel("ACTIVATE"), 5, "Activate", ["5 min - Prompt: "]),
  }),
  LEARNING_CYCLE: entry("LEARNING_CYCLE", {
    emoji: "🎯", mode: "practice", compact: false, expandable: true, hasSlides: true,
    template: () => ({
      ...emptyBlock("LEARNING_CYCLE", tpl().newLearningCycle, 20),
      sections: [
        { title: "You explain", duration: 10, steps: ["10 min - "], methods: [], materials: [] },
        { title: "Participants Practice", duration: 10, steps: ["10 min - Activity: "], methods: [], materials: [] },
      ],
    }),
  }),
  EVALUATE: entry("EVALUATE", {
    emoji: "✅", mode: "evaluate", compact: false, expandable: true, hasSlides: true,
    template: (goals, selectedActivities) => {
      // One step per activity, each covering the goals whose Bloom's/SOLO level it fits best
      const mappings = defaultEvaluateMappings(goals, selectedActivities);
      const labelled = mappings.length > 0
        ? mappings.map(m => ({
            method: m.method,
            label: "Goal " + m.lgIds.map(id => goals.findIndex(g => g.id === id) + 1).join(" & "),
          }))
        : [{ method: selectedActivities.find(isCheckFormat) || QUICK_CHECK, label: "Goal 1" }];
      const perStep = Math.max(1, Math.floor(10 / labelled.length));
      const steps = labelled.map(l => `${perStep} min - ${l.label} - ${l.method}: ${tpl().questionToAdd}`);
      return oneSection("EVALUATE", phaseLabel("EVALUATE"), perStep * labelled.length, "Check Understanding", steps);
    },
  }),
  SUMMARY: entry("SUMMARY", {
    emoji: "🏁", mode: "summary", compact: false, expandable: true, hasSlides: true,
    template: () => oneSection("SUMMARY", phaseLabel("SUMMARY"), 5, "Wrap-up", [`3 min - ${tpl().reviewKeyConcepts}`, `2 min - ${tpl().wrapUp}`]),
  }),
  BREAK: entry("BREAK", {
    emoji: "☕", mode: "break", compact: true, expandable: false, hasSlides: true,
    template: () => oneSection("BREAK", phaseLabel("BREAK"), 10, "Break", [`10 min - ${tpl().breakStep}`]),
  }),
  BUFFER: entry("BUFFER", {
    emoji: "⏳", mode: "break", compact: true, expandable: false, hasSlides: false,
    template: () => oneSection("BUFFER", phaseLabel("BUFFER"), 5, "Buffer", [`5 min - ${tpl().bufferStep}`]),
  }),
  /** Added by hand with "Custom Block"; also the fallback for unknown phases */
  CUSTOM: entry("CUSTOM", {
    emoji: "✏️", mode: "practice", compact: false, expandable: true, hasSlides: false,
  }),
};

/** The table entry of a phase; unknown phases are treated like custom blocks. */
export function phaseInfo(phase: string | undefined): PhaseInfo {
  return PHASES[(phase || "").toUpperCase()] ?? PHASES.CUSTOM;
}

/** Phases offered in the timetable's Add Block menu, in table order. */
export const ADDABLE_PHASES: { phase: string; readonly label: string; emoji: string }[] = Object.entries(PHASES)
  .filter(([, info]) => info.template)
  .map(([phase, info]) => ({ phase, get label() { return info.label; }, emoji: info.emoji }));

/** A new block of the given phase for the timetable; a custom block for any phase without a template. */
export function createBlockFromTemplate(phase: string, goals: LearningGoalPlan[], selectedActivities: string[]): ActivityBlock {
  return PHASES[phase]?.template?.(goals, selectedActivities) ?? emptyBlock("CUSTOM", PHASES.CUSTOM.label, 10);
}
