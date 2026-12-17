import type { TaskBlock, AnswerOption } from "@/lib/exam/exam-helpers";

export interface AIAnswer {
  id: string;
  task_id: string;
  exam_id: string;
  selected_option_ids: string[];
  answer_text: string | null;
  reasoning: string | null;
  provider: string;
  model: string;
  created_at: string;
}

export interface Grade {
  id: string;
  answer_id: string;
  task_id: string;
  exam_id: string;
  score: number | null;
  auto_graded: boolean;
  graded_by: string | null;
  /** The AI judge's reasoning; kept when a teacher overrides the score. */
  rationale?: string | null;
  /** Solver-catalog id of the judge model; null for a grade set by hand. */
  grader_model?: string | null;
  created_at: string;
  updated_at: string;
}

export const correctOptionIds = (task: TaskBlock): string[] =>
  (task.options ?? []).flatMap((o: AnswerOption) => (o.is_correct ? [o.id] : []));

export interface AutoGradeResult {
  isCorrect: boolean;
  score: number;
}

/**
 * Compute an auto-grade for a single-choice or multiple-choice task.
 *
 * Returns null when the task is not a choice task, no answer exists, the task
 * has no `points` set, or there are no correct options defined (in which case
 * the instructor must grade manually).
 */
export const autoGradeChoiceTask = (
  task: TaskBlock,
  answer: AIAnswer | undefined,
): AutoGradeResult | null => {
  if (task.type === "text") return null;
  if (task.points == null || task.points <= 0) return null;
  const correct = correctOptionIds(task);
  if (correct.length === 0) return null;
  if (!answer) return null;
  const correctSet = new Set(correct);
  const pickedSet = new Set(answer.selected_option_ids ?? []);
  const isCorrect =
    correctSet.size === pickedSet.size &&
    [...correctSet].every((id) => pickedSet.has(id));
  return { isCorrect, score: isCorrect ? task.points : 0 };
};

/**
 * Whether a score set in the grading panel differs from the saved one. Saving
 * an unchanged score would turn an AI grade into a manual one.
 */
export const scoreChanged = (next: number | null, saved: number | null | undefined): boolean =>
  next !== (saved ?? null);

/**
 * A typed score on leaving the input: clamped to `[0, points]`, null for an
 * emptied field, and whether it differs from the score shown before the edit
 * (only a change is saved, so an AI grade a teacher merely clicked into stays
 * an AI grade). Null when the input is not a number.
 */
export const scoreEdit = (
  input: string,
  shown: number | null,
  points: number | null,
): { score: number | null; changed: boolean } | null => {
  if (input.trim() === "") return { score: null, changed: scoreChanged(null, shown) };
  let score = Number(input);
  if (!Number.isFinite(score)) return null;
  score = Math.max(0, score);
  if (points != null) score = Math.min(score, points);
  return { score, changed: scoreChanged(score, shown) };
};

/** Effective score the UI should display for a task. */
export const effectiveScore = (
  task: TaskBlock,
  grade: Grade | undefined,
  answer: AIAnswer | undefined,
): { score: number | null; source: "manual" | "auto" | "pending" } => {
  if (grade && grade.score != null) {
    return { score: grade.score, source: grade.auto_graded ? "auto" : "manual" };
  }
  const auto = autoGradeChoiceTask(task, answer);
  if (auto) return { score: auto.score, source: "auto" };
  return { score: null, source: "pending" };
};

export const examTotals = (
  tasks: TaskBlock[],
  grades: Map<string, Grade>,
  answers: Map<string, AIAnswer>,
) => {
  let earned = 0;
  let max = 0;
  let pending = 0;
  for (const task of tasks) {
    const points = task.points ?? 0;
    max += points;
    const eff = effectiveScore(task, grades.get(task.id), answers.get(task.id));
    if (eff.score == null) pending += 1;
    else earned += eff.score;
  }
  return { earned, max, pending };
};

/** Earned/max/pct rollup for an arbitrary subset of tasks. */
export const scoreRollup = (
  tasks: TaskBlock[],
  grades: Map<string, Grade>,
  answers: Map<string, AIAnswer>,
) => {
  const max = tasks.reduce((s, tk) => s + (tk.points ?? 0), 0);
  const earned = tasks.reduce((s, tk) => {
    const eff = effectiveScore(tk, grades.get(tk.id), answers.get(tk.id));
    return s + (eff.score ?? 0);
  }, 0);
  return { count: tasks.length, earned, max, pct: max > 0 ? Math.round((earned / max) * 100) : 0 };
};

/** Compact "{count} tasks · {earned}/{max} ({pct}%)" label for a score rollup. */
export const formatScoreSummary = ({
  count,
  earned,
  max,
  pct,
}: {
  count: number;
  earned: number;
  max: number;
  pct: number;
}): string => `${count} tasks · ${earned}/${max} (${pct}%)`;

export interface GoalRollup {
  goalId: string;
  count: number;
  earned: number;
  max: number;
  pct: number;
}

/**
 * Per-learning-goal score rollup, in first-seen order across the tasks. Goal ids
 * live on `tasks.learning_goal_ids`, so this works even when the goal texts
 * can't be resolved.
 */
export const goalRollup = (
  tasks: TaskBlock[],
  grades: Map<string, Grade>,
  answers: Map<string, AIAnswer>,
): GoalRollup[] => {
  const tasksByGoal = new Map<string, TaskBlock[]>();
  for (const tk of tasks) {
    const seen = new Set<string>();
    for (const id of tk.learning_goal_ids ?? []) {
      if (seen.has(id)) continue;
      seen.add(id);
      const list = tasksByGoal.get(id);
      if (list) list.push(tk);
      else tasksByGoal.set(id, [tk]);
    }
  }
  return [...tasksByGoal].map(([goalId, goalTasks]) => ({
    goalId,
    ...scoreRollup(goalTasks, grades, answers),
  }));
};
