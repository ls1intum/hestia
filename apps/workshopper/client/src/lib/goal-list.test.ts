import { describe, expect, it } from "vitest";
import { parseGoalList } from "./goal-list";

describe("parseGoalList", () => {
  it("strips bullets and numbering", () => {
    const text = [
      "Lernziele:",
      "- erklären, was ein Prompt ist",
      "• vergleichen zwei Prompting-Strategien",
      "1. anwenden von Few-Shot-Prompting",
      "2) bewerten von KI-Antworten",
      "a) formulieren eigene Prompts",
      "(3) reflektieren den Einsatz",
      "LG 4: begründen die Wahl",
      "",
      "   ",
    ].join("\n");
    expect(parseGoalList(text)).toEqual([
      "erklären, was ein Prompt ist",
      "vergleichen zwei Prompting-Strategien",
      "anwenden von Few-Shot-Prompting",
      "bewerten von KI-Antworten",
      "formulieren eigene Prompts",
      "reflektieren den Einsatz",
      "begründen die Wahl",
    ]);
  });

  it("keeps numbers and abbreviations that are part of the goal", () => {
    expect(parseGoalList("1.5-fache Last berechnen\nz.B. Tests schreiben")).toEqual([
      "1.5-fache Last berechnen",
      "z.B. Tests schreiben",
    ]);
  });

  it("drops duplicates and handles Windows line breaks", () => {
    expect(parseGoalList("- Ziel eins\r\n- ziel  eins\r\n- Ziel zwei")).toEqual(["Ziel eins", "Ziel zwei"]);
  });
});
