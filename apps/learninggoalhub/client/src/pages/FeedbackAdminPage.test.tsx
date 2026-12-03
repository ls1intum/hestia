// @vitest-environment jsdom
import "../test/dom.ts";
import { describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { FeedbackError, type FeedbackReport } from "../lib/feedback.ts";

const listFeedback = vi.fn();
const setFeedbackStatus = vi.fn();
vi.mock("../lib/feedback.ts", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../lib/feedback.ts")>()),
  listFeedback: (...args: unknown[]) => listFeedback(...args),
  setFeedbackStatus: (...args: unknown[]) => setFeedbackStatus(...args),
}));

const { default: FeedbackAdminPage } = await import("./FeedbackAdminPage.tsx");

const report: FeedbackReport = {
  id: "r1",
  kind: "BUG",
  text: "Export bricht ab",
  tool: "WORKSHOPPER",
  page: "/workshopper/wizard/goals",
  courseId: null,
  userAgent: "TestBrowser/1.0",
  contactEmail: "a@uni.test",
  status: "NEW",
  createdAt: "2026-11-30T10:00:00Z",
};

function renderPage() {
  render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter>
        <FeedbackAdminPage />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("FeedbackAdminPage", () => {
  it("lists new reports with their context and closes one", async () => {
    listFeedback.mockResolvedValue([report]);
    setFeedbackStatus.mockResolvedValue({ ...report, status: "DONE", contactEmail: null });
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByText("Export bricht ab")).toBeTruthy();
    expect(listFeedback).toHaveBeenCalledWith("NEW");
    expect(screen.getByText("/workshopper/wizard/goals")).toBeTruthy();
    expect(screen.getByRole("link", { name: "a@uni.test" }).getAttribute("href")).toBe("mailto:a%40uni.test");

    await user.click(screen.getByRole("button", { name: "Erledigt" }));
    expect(setFeedbackStatus).toHaveBeenCalledWith("r1", "DONE");

    await user.selectOptions(screen.getByRole("combobox", { name: "Status" }), "Alle");
    expect(listFeedback).toHaveBeenLastCalledWith(null);
  });

  it("keeps a hostile address inside the mailto: link's recipient", async () => {
    const hostile = "x@a.de?cc=evil%40x.com";
    listFeedback.mockResolvedValue([{ ...report, contactEmail: hostile }]);
    renderPage();

    const href = (await screen.findByRole("link", { name: hostile })).getAttribute("href") ?? "";
    expect(href).toBe(`mailto:${encodeURIComponent(hostile)}`);
    expect(href).not.toContain("?");
  });

  it("tells a non-admin that the page is for platform admins", async () => {
    listFeedback.mockRejectedValue(new FeedbackError(403));
    renderPage();

    expect(await screen.findByText(/nur für Plattform-Admins/)).toBeTruthy();
  });
});
