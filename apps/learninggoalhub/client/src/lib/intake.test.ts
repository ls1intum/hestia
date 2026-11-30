// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { fileOf } from "../test/files.ts";
import { MAX_TOTAL_BYTES, fileSelectionError, submit, uploadFailure } from "./intake.ts";

const MB = 1024 * 1024;

describe("fileSelectionError", () => {
  it("accepts files that leave room for the multipart overhead", () => {
    const files = [fileOf("a.pdf", 50 * MB), fileOf("b.pdf", 50 * MB), fileOf("c.pdf", 50 * MB), fileOf("d.pdf", 49 * MB)];
    expect(fileSelectionError(files)).toBeNull();
  });

  it("rejects files of exactly 200 MB, since the request body adds headers and form fields", () => {
    const files = [fileOf("a.pdf", 50 * MB), fileOf("b.pdf", 50 * MB), fileOf("c.pdf", 50 * MB), fileOf("d.pdf", 50 * MB)];
    expect(files.reduce((sum, f) => sum + f.size, 0)).toBe(MAX_TOTAL_BYTES);
    expect(fileSelectionError(files)).toMatch(/höchstens 200 MB pro Upload/);
  });

  it("rejects files that together exceed 200 MB, although each is small enough", () => {
    const files = [1, 2, 3, 4, 5].map((n) => fileOf(`teil-${n}.pdf`, 45 * MB));
    expect(fileSelectionError(files)).toBe(
      "Zusammen sind die Dateien 225.0 MB groß, höchstens 200 MB pro Upload sind möglich. Bitte laden Sie einen Teil in einem zweiten Durchgang hoch.",
    );
  });

  it("names a single file over 50 MB before the total", () => {
    expect(fileSelectionError([fileOf("gross.pdf", 51 * MB)])).toBe("Diese Datei ist größer als 50 MB: gross.pdf");
  });
});

describe("uploadFailure", () => {
  it("explains a 413 with both size limits", () => {
    expect(uploadFailure(413)).toBe(
      "Der Upload ist zu groß: höchstens 50 MB je Datei und 200 MB insgesamt. Bitte laden Sie einen Teil in einem zweiten Durchgang hoch.",
    );
  });

  it("explains a 429 as the limit of the last 24 hours", () => {
    expect(uploadFailure(429)).toBe(
      "Sie haben in den letzten 24 Stunden schon die höchste Zahl an Uploads erreicht. Bitte versuchen Sie es später wieder.",
    );
  });
});

describe("submit", () => {
  afterEach(() => vi.unstubAllGlobals());

  it.each([413, 429])("shows only the German text for a %i, not the server's English reason", async (status) => {
    const body = JSON.stringify({ code: "x", message: "At most 10 submissions per day" });
    vi.stubGlobal("fetch", async () => new Response(body, { status }));
    const form = {
      terms: { version: "1", sha256: "abc" },
      files: [fileOf("folien.pdf", 1)],
      confirmedTerms: true,
      consentResearch: false,
      consentReplicationPackage: false,
      courseTitle: "",
      contactEmail: "",
      note: "",
    };
    await expect(submit(form)).rejects.toThrow(new Error(uploadFailure(status)));
  });
});
