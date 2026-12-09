import { describe, expect, it } from "vitest";
import { addMinutes, minutesOfDay, rangeMinutes } from "./time-range";

describe("time range", () => {
  it("computes the minutes between two times", () => {
    expect(rangeMinutes("09:30", "17:00")).toBe(450);
    expect(rangeMinutes("9:00", "10:30")).toBe(90);
  });

  it("rejects an end before the start and invalid times", () => {
    expect(rangeMinutes("14:00", "10:00")).toBeNull();
    expect(rangeMinutes("10:00", "10:00")).toBeNull();
    expect(rangeMinutes("25:00", "26:00")).toBeNull();
    expect(rangeMinutes(undefined, "10:00")).toBeNull();
    expect(minutesOfDay("abc")).toBeNull();
  });

  it("adds minutes to a start time", () => {
    expect(addMinutes("09:30", 90)).toBe("11:00");
    expect(addMinutes("23:30", 60)).toBeNull();
  });
});
