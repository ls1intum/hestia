import { describe, expect, it } from "vitest";
import { blockLearningGoal } from "./block-goal";
import { buildSessionExport, exportFileName, toOpenSlidesCsv } from "./openslides-export";
import { sessionPrepItems } from "./session-prep";
import type { ActivityBlock, LearningGoalPlan, WorkshopSession } from "./workshop-generator";

const goal = (id: string, text: string): LearningGoalPlan => ({ id, goal: text, prerequisites: [], achieveActivities: [], assessActivities: [] });
const goals = [goal("a", "Explain entropy"), goal("b", "Compute information gain")];

const block = (phase: string, label: string, duration: number, extra: Partial<ActivityBlock> = {}): ActivityBlock => ({
  phase, phaseLabel: label, goalTag: "", objective: "", description: "", methods: [], materials: [], duration, ...extra,
});

const cycle = (label: string, extra: Partial<ActivityBlock> = {}) => block("LEARNING_CYCLE", label, 20, {
  methods: ["Think-Pair-Share"],
  sections: [
    { title: "You explain", duration: 10, steps: ["10 min - Define entropy"], methods: [], materials: [] },
    { title: "Participants Practice", duration: 10, steps: ["10 min - Activity: Compute it for a coin"], methods: ["Think-Pair-Share"], materials: ["Worksheet"] },
  ],
  ...extra,
});

describe("blockLearningGoal", () => {
  it("uses the block's own learningGoal field first", () => {
    const b = cycle("Anything", { learningGoal: "Compute information gain" });
    expect(blockLearningGoal(b, [b], goals)).toEqual({ text: "Compute information gain", index: 2 });
  });

  it("resolves the goal tag", () => {
    const b = cycle("Anything", { goalTag: "LG2" });
    expect(blockLearningGoal(b, [b], goals)?.index).toBe(2);
  });

  it("matches the title against the goals", () => {
    const b = cycle("LG1: Explain entropy");
    expect(blockLearningGoal(b, [b], goals)).toEqual({ text: "Explain entropy", index: 1 });
  });

  it("falls back to the position among the learning cycles", () => {
    const first = cycle("Intro"), second = cycle("Practice");
    const blocks = [block("ARRIVE", "Welcome", 5), first, second];
    expect(blockLearningGoal(second, blocks, goals)?.text).toBe("Compute information gain");
  });

  it("has no goal for other phases", () => {
    const b = block("BREAK", "Pause", 5);
    expect(blockLearningGoal(b, [b], goals)).toBeNull();
  });
});

describe("buildSessionExport", () => {
  const session: WorkshopSession = {
    title: "Decision Trees",
    blocks: [block("ARRIVE", "Welcome", 5), cycle("Explain entropy"), block("BREAK", "Pause", 10)],
  };

  it("lists the blocks in order with times, goal, steps and materials", () => {
    const data = buildSessionExport(session, { duration: 30, participants: 20 }, goals, new Date("2026-12-09T10:00:00Z"));
    expect(data.totalDuration).toBe(35);
    expect(data.plannedDuration).toBe(30);
    expect(data.blocks.map(b => [b.start, b.end])).toEqual([["0:00", "0:05"], ["0:05", "0:25"], ["0:25", "0:35"]]);
    const c = data.blocks[1];
    expect(c.learningGoal).toBe("Explain entropy");
    expect(c.lecturerSteps).toEqual(["Define entropy"]);
    expect(c.participantSteps).toEqual(["Compute it for a coin"]);
    expect(c.materials).toEqual(["Worksheet"]);
    expect(c.phaseLabel).toBe("Lernzyklus");
  });

  it("writes an OpenSlides agenda CSV with one quoted row per block", () => {
    const csv = toOpenSlidesCsv(buildSessionExport(session, { duration: 35 }, goals));
    const lines = csv.trim().split("\r\n");
    expect(lines[0]).toBe('"title","text","agenda_duration","agenda_comment","agenda_type"');
    expect(lines).toHaveLength(4);
    expect(lines[2]).toContain("<strong>Lernziel:</strong> Explain entropy");
    expect(lines[2]).toMatch(/,"20","0:05–0:25","common"$/);
    expect(lines[3]).toMatch(/"internal"$/);
  });

  it("escapes quotes and HTML", () => {
    const s: WorkshopSession = { blocks: [block("CUSTOM", 'Say "hi" <now>', 5)] };
    const csv = toOpenSlidesCsv(buildSessionExport(s, {}, []));
    expect(csv).toContain('"Say ""hi"" <now>"');
    const text = buildSessionExport({ blocks: [cycle("X", { sections: [{ title: "You explain", duration: 5, steps: ["5 min - a < b"], methods: [], materials: [] }] })] }, {}, []);
    expect(toOpenSlidesCsv(text)).toContain("a &lt; b");
  });

  it("builds a safe file name", () => {
    expect(exportFileName("Bäume: Teil 1/2", "csv")).toBe("Workshopper-OpenSlides-Bäume-Teil-1-2.csv");
    expect(exportFileName(undefined, "json")).toBe("Workshopper-OpenSlides-Sitzung.json");
  });
});

describe("sessionPrepItems", () => {
  it("derives items from the timetable and appends the lecturer's own", () => {
    const session: WorkshopSession = { blocks: [cycle("Entropy", { blockId: "b1" })] };
    const items = sessionPrepItems(session, [{ id: "x", text: "Raum buchen" }]);
    expect(items.map(i => i.taskId)).toEqual(["prep-openslides", "prep-content-b1", "prep-material-b1", "prep-custom-x"]);
    expect(items[3]).toMatchObject({ custom: true, itemId: "x", text: "Raum buchen" });
  });
});
