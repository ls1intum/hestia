// @vitest-environment jsdom
import "../test/dom.ts";
import { readFileSync } from "node:fs";
import { afterEach, describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { FeedbackButton, type FeedbackClasses } from "./FeedbackButton.tsx";

const classes: FeedbackClasses = { button: "", panel: "", primary: "", secondary: "", input: "", muted: "", error: "" };

function answer(status: number) {
  const fetchMock = vi.fn().mockResolvedValue(new Response(status === 201 ? '{"id":"1"}' : "", { status }));
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

afterEach(() => vi.unstubAllGlobals());

describe("FeedbackButton", () => {
  it("sends a report with its context, without the query string", async () => {
    const fetchMock = answer(201);
    window.history.pushState({}, "", "/courses/c1?token=secret");
    document.cookie = "XSRF-TOKEN=tok";
    const user = userEvent.setup();
    render(<FeedbackButton tool="LEARNINGGOALHUB" courseId="c1" classes={classes} />);

    await user.click(screen.getByRole("button", { name: "Feedback" }));
    await user.click(screen.getByRole("radio", { name: "Fehler" }));
    await user.type(screen.getByRole("textbox", { name: "Was ist passiert?" }), "Export bricht ab");
    await user.type(screen.getByRole("textbox", { name: /E-Mail/ }), "a@uni.test");
    await user.click(screen.getByRole("button", { name: "Senden" }));

    expect(await screen.findByText(/Danke/)).toBeTruthy();
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/core/api/feedback");
    expect(init.method).toBe("POST");
    expect(init.headers["X-XSRF-TOKEN"]).toBe("tok");
    expect(JSON.parse(init.body)).toEqual({
      kind: "BUG",
      text: "Export bricht ab",
      tool: "LEARNINGGOALHUB",
      page: "/courses/c1",
      courseId: "c1",
      contactEmail: "a@uni.test",
    });
  });

  it("says so when the daily limit is reached", async () => {
    answer(429);
    const user = userEvent.setup();
    render(<FeedbackButton tool="LEARNINGGOALHUB" classes={classes} />);

    await user.click(screen.getByRole("button", { name: "Feedback" }));
    await user.type(screen.getByRole("textbox", { name: "Was wünschen Sie sich?" }), "Mehr Farben");
    await user.click(screen.getByRole("button", { name: "Senden" }));

    expect((await screen.findByRole("alert")).textContent).toMatch(/morgen/);
  });

  it("is the same file in ExamLense and Workshopper", () => {
    const read = (path: string) => readFileSync(new URL(path, import.meta.url), "utf8");
    const own = read("./FeedbackButton.tsx");
    expect(read("../../../../examlense/client/src/components/shared/chrome/FeedbackButton.tsx")).toBe(own);
    expect(read("../../../../workshopper/client/src/components/FeedbackButton.tsx")).toBe(own);
  });
});
