// @vitest-environment jsdom
import "../test/dom.ts";
import { describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";

vi.mock("../lib/intake.ts", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../lib/intake.ts")>()),
  fetchTerms: async () => ({ version: "2026-11-30", sha256: "abc", text: "Bedingungen" }),
  fetchMe: async () => ({}),
  fetchMine: async () => [],
  submit: vi.fn(),
}));

const { default: IntakePage } = await import("./IntakePage.tsx");

function fileOf(name: string, bytes: number): File {
  const file = new File(["x"], name);
  Object.defineProperty(file, "size", { value: bytes });
  return file;
}

describe("IntakePage upload limits", () => {
  it("blocks the upload while the files together exceed 200 MB, and frees it once one is removed", async () => {
    const user = userEvent.setup({ applyAccept: false });
    render(
      <QueryClientProvider client={new QueryClient()}>
        <IntakePage />
      </QueryClientProvider>,
    );
    const files = [1, 2, 3, 4, 5].map((n) => fileOf(`teil-${n}.pdf`, 45 * 1024 * 1024));
    await user.upload(screen.getByLabelText("Dateien auswählen"), files);
    await user.click(screen.getByRole("checkbox", { name: /Ich akzeptiere/ }));

    expect(screen.getByText(/höchstens 200 MB pro Upload/)).toBeTruthy();
    const button = await screen.findByRole<HTMLButtonElement>("button", { name: "Hochladen" });
    expect(button.disabled).toBe(true);

    await user.click(screen.getByRole("button", { name: "teil-5.pdf entfernen" }));
    expect(screen.queryByText(/höchstens 200 MB pro Upload/)).toBeNull();
    expect(button.disabled).toBe(false);
  });
});
