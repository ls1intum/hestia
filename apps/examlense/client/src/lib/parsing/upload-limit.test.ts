import { afterEach, describe, expect, it } from "vitest";
import {
  getMaxUploadBytes,
  maxUploadLabel,
  PDF_PRECHECK_MESSAGES,
  quickCheckUpload,
  setMaxUploadBytes,
} from "./pdf-precheck";

const MB = 1024 * 1024;
const pdf = (bytes: number) =>
  ({ name: "exam.pdf", type: "application/pdf", size: bytes }) as File;

describe("upload limit from the server", () => {
  afterEach(() => setMaxUploadBytes(50 * MB));

  it("follows the limit the server sends and ignores missing values", () => {
    setMaxUploadBytes(20 * MB);
    expect(getMaxUploadBytes()).toBe(20 * MB);
    expect(maxUploadLabel()).toBe("20 MB");
    expect(quickCheckUpload(pdf(21 * MB))).toBe(PDF_PRECHECK_MESSAGES.tooLarge);
    expect(PDF_PRECHECK_MESSAGES.tooLarge).toContain("20 MB");
    expect(quickCheckUpload(pdf(19 * MB))).toBeNull();

    setMaxUploadBytes(undefined);
    setMaxUploadBytes(0);
    expect(getMaxUploadBytes()).toBe(20 * MB);
  });
});
