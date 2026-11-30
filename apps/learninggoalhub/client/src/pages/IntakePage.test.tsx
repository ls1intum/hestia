// @vitest-environment jsdom
import "../test/dom.ts";
import { describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";

const submit = vi.fn();
vi.mock("../lib/intake.ts", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../lib/intake.ts")>()),
  fetchTerms: async () => ({ version: "2026-11-30", sha256: "abc", text: "Bedingungen" }),
  fetchMe: async () => ({}),
  fetchMine: async () => [],
  submit: (...args: unknown[]) => submit(...args),
}));

const { default: IntakePage } = await import("./IntakePage.tsx");

const research = () => screen.getByRole<HTMLInputElement>("checkbox", { name: /Für die Forschung/ });
const replication = () => screen.getByRole<HTMLInputElement>("checkbox", { name: /Replikationspaket/ });

describe("IntakePage", () => {
  it("leaves both research consents unchecked, also for the next upload", async () => {
    submit.mockResolvedValue({ id: "1" });
    const user = userEvent.setup();
    render(
      <QueryClientProvider client={new QueryClient()}>
        <IntakePage />
      </QueryClientProvider>,
    );
    expect(research().checked).toBe(false);
    expect(replication().checked).toBe(false);

    await user.click(research());
    await user.upload(screen.getByLabelText("Dateien auswählen"), new File(["x"], "folien.pdf"));
    await user.click(screen.getByRole("checkbox", { name: /Ich akzeptiere/ }));
    await user.click(await screen.findByRole("button", { name: "Hochladen" }));
    await user.click(await screen.findByRole("button", { name: "Weiteres Material hochladen" }));

    expect(research().checked).toBe(false);
    expect(replication().checked).toBe(false);
  });
});
