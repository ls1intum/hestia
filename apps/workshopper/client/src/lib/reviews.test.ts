import { afterEach, describe, expect, it } from "vitest";
import { reviewReasonLabel, reviewTargetKind, reviewTargetName } from "./reviews";
import { storeLanguage } from "@/i18n";

describe("review labels", () => {
  afterEach(() => storeLanguage("de"));

  it("names the reason", () => {
    expect(reviewReasonLabel("GOAL_CHANGED")).toBe("Lernziel geändert");
    expect(reviewReasonLabel("GOAL_REMOVED")).toBe("Lernziel entfernt");
  });

  it("names the kind of the target by module and type", () => {
    expect(reviewTargetKind({ module: "TEACHING", targetType: "SESSION" })).toBe("Sitzung");
    expect(reviewTargetKind({ module: "ASSESSMENT", targetType: "TASK" })).toBe("Prüfungsaufgabe");
    expect(reviewTargetKind({ module: "MATERIALS", targetType: "DOCUMENT" })).toBe("Dokument");
  });

  it("uses the label when there is one and the kind otherwise", () => {
    expect(reviewTargetName({ module: "TEACHING", targetType: "SESSION", targetLabel: "Intro" })).toBe("Sitzung: Intro");
    expect(reviewTargetName({ module: "MATERIALS", targetType: "DOCUMENT", targetLabel: null })).toBe("Dokument");
  });

  it("follows the UI language", () => {
    storeLanguage("en");
    expect(reviewReasonLabel("GOAL_CHANGED")).toBe("Learning goal changed");
    expect(reviewTargetName({ module: "TEACHING", targetType: "SESSION", targetLabel: "Intro" })).toBe("Session: Intro");
  });
});
