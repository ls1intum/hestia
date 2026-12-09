import { LearningGoalPlan } from "@/lib/workshop-generator";

/**
 * Best-fit activity for a learning goal from its Bloom's and SOLO levels.
 * Keep in sync with server/src/main/java/de/tum/cit/hestia/teaching/usecase/ActivityRecommender.java.
 */

/** The fallback check when none of the user's activities works as a check: a short question, no equipment. */
export const QUICK_CHECK = "Quick Check";

type LevelTable = { name: string; activities: string[] }[];

/** Bloom's levels from lowest to highest, each with its best-fit activities in order of preference. */
const BLOOM: LevelTable = [
  { name: "remember", activities: ["Quiz / Polls"] },
  { name: "understand", activities: ["Q&A Session", "Think-Pair-Share", "Concept Mapping"] },
  { name: "apply", activities: ["Worked Problem", "Hands-on Practice"] },
  { name: "analyze", activities: ["Case Study", "Group Discussion", "Concept Mapping"] },
  { name: "evaluate", activities: ["Debate", "Peer Review"] },
  { name: "create", activities: ["Design Sprint / Prototype Challenge", "Role Play"] },
];

/** SOLO levels from lowest to highest. */
const SOLO: LevelTable = [
  { name: "unistructural", activities: ["Quiz / Polls"] },
  { name: "multistructural", activities: ["Q&A Session", "Brainstorming", "Worked Problem"] },
  { name: "relational", activities: ["Concept Mapping", "Think-Pair-Share", "Group Discussion", "Case Study"] },
  { name: "extendedabstract", activities: ["Design Sprint / Prototype Challenge", "Debate", "Role Play", "Peer Review"] },
];

/** Formative checks per Bloom's level: short, with an answer that can be checked on the spot. */
const CHECK_BLOOM: LevelTable = [
  { name: "remember", activities: ["Quiz / Polls", QUICK_CHECK, "Q&A Session"] },
  { name: "understand", activities: ["Think-Pair-Share", QUICK_CHECK, "Quiz / Polls"] },
  { name: "apply", activities: ["Worked Problem", QUICK_CHECK, "Quiz / Polls"] },
  { name: "analyze", activities: ["Think-Pair-Share", "Concept Mapping", QUICK_CHECK] },
  { name: "evaluate", activities: ["Peer Review", "Think-Pair-Share", QUICK_CHECK] },
  { name: "create", activities: ["Peer Review", "Think-Pair-Share", QUICK_CHECK] },
];

/** Formative checks per SOLO level. */
const CHECK_SOLO: LevelTable = [
  { name: "unistructural", activities: ["Quiz / Polls", QUICK_CHECK] },
  { name: "multistructural", activities: [QUICK_CHECK, "Quiz / Polls", "Worked Problem"] },
  { name: "relational", activities: ["Think-Pair-Share", "Concept Mapping", QUICK_CHECK] },
  { name: "extendedabstract", activities: ["Peer Review", "Think-Pair-Share", QUICK_CHECK] },
];

/** Activities that work as a formative check (never practice formats like Hands-on Practice). */
const CHECK_FORMATS = [QUICK_CHECK, "Quiz / Polls", "Think-Pair-Share", "Worked Problem", "Q&A Session", "Peer Review", "Concept Mapping"];

const normalise = (s: string) => s.toLowerCase().replace(/[^a-z]/g, "");

/** Other names users type for a catalogue activity, mapped to its catalogue name. */
const ALIASES: Record<string, string> = {
  conceptmap: "Concept Mapping",
  conceptmaps: "Concept Mapping",
  quiz: "Quiz / Polls",
  poll: "Quiz / Polls",
  polls: "Quiz / Polls",
  quickpoll: "Quiz / Polls",
  thinkpairshare: "Think-Pair-Share",
  quickcheck: QUICK_CHECK,
};

/** Letters only, lower case, with aliases ("Concept Map") resolved to their catalogue name. */
export const canonicalActivity = (s: string) => {
  const key = normalise(s);
  return ALIASES[key] ? normalise(ALIASES[key]) : key;
};

/** True for activities that work as a formative check. */
export const isCheckFormat = (activity: string | null | undefined) =>
  !!activity && CHECK_FORMATS.some(f => canonicalActivity(f) === canonicalActivity(activity));

/** Maps "EXTENDED_ABSTRACT", "Extended abstract", "analyse" etc. to the level index, or -1. */
function levelIndex(level: string | undefined, levels: { name: string }[]): number {
  if (!level) return -1;
  const key = normalise(level).replace("analyse", "analyze");
  return levels.findIndex(l => key.includes(l.name));
}

function candidates(bloomTable: LevelTable, soloTable: LevelTable, bloom: number, solo: number): string[] {
  return Array.from(new Set([
    ...(bloom >= 0 ? bloomTable[bloom].activities : []),
    ...(solo >= 0 ? soloTable[solo].activities : []),
  ]));
}

const matchSelected = (candidate: string, selectedActivities: string[]) =>
  selectedActivities.find(s => canonicalActivity(s) === canonicalActivity(candidate));

function pick(bloomTable: LevelTable, soloTable: LevelTable, goal: Pick<LearningGoalPlan, "bloomLevel" | "soloLevel">, selectedActivities: string[]): string | null {
  const bloom = levelIndex(goal.bloomLevel, BLOOM);
  const solo = levelIndex(goal.soloLevel, SOLO);
  if (bloom < 0 && solo < 0) return null;

  if (selectedActivities.length === 0) return candidates(bloomTable, soloTable, bloom, solo)[0];

  for (let step = 0; bloom - step >= 0 || solo - step >= 0; step++) {
    for (const candidate of candidates(bloomTable, soloTable, bloom - step, solo - step)) {
      const match = matchSelected(candidate, selectedActivities);
      if (match) return match;
    }
  }
  return null;
}

/**
 * Returns the activity for a goal, or null if its level is unknown or none of the user's
 * activities fits at or below its level. With no selected activities, the first best fit is used;
 * otherwise only selected activities count, moving down one level at a time in both taxonomies.
 */
export function recommendActivity(goal: Pick<LearningGoalPlan, "bloomLevel" | "soloLevel">, selectedActivities: string[]): string | null {
  return pick(BLOOM, SOLO, goal, selectedActivities);
}

/**
 * The activity that checks a goal in the Check Understanding block: a formative check that fits the
 * goal's level among the user's activities, else any selected activity that works as a check, else
 * a Quick Check. Never a practice format such as Hands-on Practice.
 */
export function recommendCheck(goal: Pick<LearningGoalPlan, "bloomLevel" | "soloLevel">, selectedActivities: string[]): string {
  const fit = pick(CHECK_BLOOM, CHECK_SOLO, goal, selectedActivities);
  if (fit) return fit;
  for (const format of CHECK_FORMATS) {
    const match = matchSelected(format, selectedActivities);
    if (match) return match;
  }
  return QUICK_CHECK;
}

/**
 * Default activity-to-goal mapping for the Check Understanding block: each goal gets the formative
 * check that fits its level (see recommendCheck), and goals that share an activity are assessed
 * together in one box.
 */
export function defaultEvaluateMappings(goals: LearningGoalPlan[], selectedActivities: string[]): { method: string; lgIds: string[] }[] {
  const byMethod = new Map<string, string[]>();
  goals.forEach(g => {
    const method = recommendCheck(g, selectedActivities);
    byMethod.set(method, [...(byMethod.get(method) || []), g.id]);
  });
  return Array.from(byMethod, ([method, lgIds]) => ({ method, lgIds }));
}
