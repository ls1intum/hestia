import { describe, expect, it } from "vitest";

import { scoreChanged, scoreEdit } from "./grading";

describe("scoreChanged", () => {
  it("is false for the saved score, so releasing the slider in place keeps an AI grade", () => {
    expect(scoreChanged(2.5, 2.5)).toBe(false);
  });

  it("is true for a new score and for a first score on an ungraded task", () => {
    expect(scoreChanged(3, 2.5)).toBe(true);
    expect(scoreChanged(0, undefined)).toBe(true);
    expect(scoreChanged(0, null)).toBe(true);
  });
});

describe("scoreEdit", () => {
  it("reports no change when the shown score is left as it was", () => {
    expect(scoreEdit("2.5", 2.5, 4)).toEqual({ score: 2.5, changed: false });
    expect(scoreEdit("", null, 4)).toEqual({ score: null, changed: false });
  });

  it("reports a typed score that differs from the shown one", () => {
    expect(scoreEdit("3", 2.5, 4)).toEqual({ score: 3, changed: true });
    expect(scoreEdit("1", null, 4)).toEqual({ score: 1, changed: true });
  });

  it("clamps to the task's points and to zero before comparing", () => {
    expect(scoreEdit("7", 4, 4)).toEqual({ score: 4, changed: false });
    expect(scoreEdit("-1", 2, 4)).toEqual({ score: 0, changed: true });
    expect(scoreEdit("9", 1, null)).toEqual({ score: 9, changed: true });
  });

  it("clears a shown score when the field is emptied", () => {
    expect(scoreEdit("", 2, 4)).toEqual({ score: null, changed: true });
  });

  it("ignores input that is not a number", () => {
    expect(scoreEdit("abc", 2, 4)).toBeNull();
  });
});
