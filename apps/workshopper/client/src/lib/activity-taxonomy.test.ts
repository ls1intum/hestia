import { describe, expect, it } from "vitest";
import { QUICK_CHECK, defaultEvaluateMappings, isCheckFormat, recommendActivity, recommendCheck } from "./activity-taxonomy";
import type { LearningGoalPlan } from "./workshop-generator";

const goal = (id: string, bloomLevel?: string, soloLevel?: string): LearningGoalPlan =>
  ({ id, goal: id, originalGoal: id, prerequisites: [], achieveActivities: [], assessActivities: [], bloomLevel, soloLevel } as LearningGoalPlan);

describe("activity taxonomy", () => {
  it("treats a typed 'Concept Map' as the catalogue's Concept Mapping", () => {
    expect(recommendActivity(goal("g", "Analyze"), ["Quiz / Polls", "Concept Map"])).toBe("Concept Map");
    expect(recommendActivity(goal("g", "Create", "Extended abstract"), ["Quiz / Polls", "Think-Pair-Share", "Concept Mapping"]))
      .toBe("Concept Mapping");
  });

  it("checks understanding with a check, never with practice", () => {
    expect(recommendActivity(goal("g", "Apply"), ["Hands-on Practice", "Think-Pair-Share"])).toBe("Hands-on Practice");
    expect(recommendCheck(goal("g", "Apply"), ["Hands-on Practice", "Think-Pair-Share"])).toBe("Think-Pair-Share");
    expect(recommendCheck(goal("g", "Apply"), ["Hands-on Practice"])).toBe(QUICK_CHECK);
    expect(recommendCheck(goal("g"), ["Hands-on Practice"])).toBe(QUICK_CHECK);
    expect(isCheckFormat("Hands-on Practice")).toBe(false);
  });

  it("default mappings group goals by their check", () => {
    const mappings = defaultEvaluateMappings([goal("a", "Apply"), goal("b", "Apply"), goal("c", "Evaluate")], ["Hands-on Practice", "Worked Problem", "Peer Review"]);
    expect(mappings).toEqual([
      { method: "Worked Problem", lgIds: ["a", "b"] },
      { method: "Peer Review", lgIds: ["c"] },
    ]);
  });
});
