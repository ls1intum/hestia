import type { ActivityBlock, LearningGoalPlan } from "./workshop-generator";
import { stripLgPrefix } from "./workshop-generator";

/** The learning goal a learning cycle block has to achieve; `index` is 1-based, 0 when unknown. */
export interface BlockGoal {
  text: string;
  index: number;
}

const normalize = (s: string) => stripLgPrefix(s || "").toLowerCase().replace(/\s+/g, " ").trim();

/**
 * Finds the learning goal of a learning cycle block. In order: the block's own `learningGoal`
 * text (set by the server), its `goalTag` ("g2", "LG2", "2") or `lgIndex`, a title equal to a goal
 * (the skeleton titles each cycle with its goal), and finally its position among the learning
 * cycle blocks when there is one cycle per goal. Other blocks have no goal (null).
 */
export function blockLearningGoal(block: ActivityBlock, blocks: ActivityBlock[], goals: LearningGoalPlan[]): BlockGoal | null {
  if (block.phase !== "LEARNING_CYCLE") return null;
  const goalTexts = goals.map(g => g.goal || "");
  const at = (index: number): BlockGoal | null =>
    index >= 1 && index <= goalTexts.length && goalTexts[index - 1] ? { text: stripLgPrefix(goalTexts[index - 1]), index } : null;

  const own = block.learningGoal?.trim();
  if (own) {
    const i = goalTexts.findIndex(g => normalize(g) === normalize(own));
    return { text: stripLgPrefix(own), index: i + 1 };
  }

  const tagNumber = parseInt((block.goalTag || "").replace(/^\D*/, ""), 10);
  const byTag = Number.isNaN(tagNumber) ? null : at(tagNumber);
  if (byTag) return byTag;

  const byIndex = block.lgIndex ? at(block.lgIndex) : null;
  if (byIndex) return byIndex;

  const title = normalize(block.phaseLabel || "");
  const byTitle = title ? goalTexts.findIndex(g => normalize(g) === title) : -1;
  if (byTitle >= 0) return at(byTitle + 1);

  const cycles = blocks.filter(b => b.phase === "LEARNING_CYCLE");
  if (cycles.length === goalTexts.length) {
    const position = cycles.indexOf(block);
    if (position >= 0) return at(position + 1);
  }
  return null;
}
