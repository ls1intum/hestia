import { describe, expect, it } from "vitest";
import { MAX_TOTAL_BYTES, fileSelectionError, uploadFailure } from "./intake.ts";

const MB = 1024 * 1024;

function fileOf(name: string, bytes: number): File {
  const file = new File(["x"], name);
  Object.defineProperty(file, "size", { value: bytes });
  return file;
}

describe("fileSelectionError", () => {
  it("accepts files that together reach exactly the total limit", () => {
    const files = [fileOf("a.pdf", 50 * MB), fileOf("b.pdf", 50 * MB), fileOf("c.pdf", 50 * MB), fileOf("d.pdf", 50 * MB)];
    expect(files.reduce((sum, f) => sum + f.size, 0)).toBe(MAX_TOTAL_BYTES);
    expect(fileSelectionError(files)).toBeNull();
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

  it("explains a 429 as the daily limit that resets tomorrow", () => {
    expect(uploadFailure(429)).toBe(
      "Sie haben heute schon die höchste Zahl an Uploads erreicht. Bitte versuchen Sie es morgen wieder.",
    );
  });
});
