// @vitest-environment jsdom
import "../test/dom.ts";
import { readFileSync } from "node:fs";
import { Suspense } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { act, render, screen, waitFor } from "@testing-library/react";
import ErrorBoundary from "../components/ErrorBoundary.tsx";
import { lazyPage } from "./lazy-page.ts";

const Page = () => <p>page</p>;
const reload = vi.fn();

describe("lazyPage", () => {
  beforeEach(() => {
    sessionStorage.clear();
    reload.mockClear();
    vi.stubGlobal("location", { ...window.location, reload });
    return () => vi.unstubAllGlobals();
  });

  it("shows the fallback until the chunk is there", async () => {
    const Lazy = lazyPage(async () => ({ default: Page }));
    render(<Suspense fallback="loading"><Lazy /></Suspense>);
    expect(screen.getByText("loading")).toBeTruthy();
    expect(await screen.findByText("page")).toBeTruthy();
    expect(reload).not.toHaveBeenCalled();
  });

  it("reloads once when the chunk is gone, and does not loop", async () => {
    const gone = () => Promise.reject(new Error("404"));
    const First = lazyPage<typeof Page>(gone);
    const view = render(<Suspense fallback="loading"><First /></Suspense>);
    await waitFor(() => expect(reload).toHaveBeenCalledTimes(1));
    expect(screen.getByText("loading")).toBeTruthy();
    view.unmount();

    // The same page right after the reload: the error surfaces instead of another reload.
    vi.spyOn(console, "error").mockImplementation(() => {});
    const Second = lazyPage<typeof Page>(gone);
    render(<ErrorBoundary fallback="failed"><Suspense fallback="loading"><Second /></Suspense></ErrorBoundary>);
    expect(await screen.findByText("failed")).toBeTruthy();
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it("shows the error when the user stops the reload", async () => {
    vi.useFakeTimers();
    try {
      vi.spyOn(console, "error").mockImplementation(() => {});
      const Lazy = lazyPage<typeof Page>(() => Promise.reject(new Error("404")));
      render(<ErrorBoundary fallback="failed"><Suspense fallback="loading"><Lazy /></Suspense></ErrorBoundary>);
      await act(() => vi.advanceTimersByTimeAsync(9_000));
      expect(screen.getByText("loading")).toBeTruthy();
      await act(() => vi.advanceTimersByTimeAsync(2_000));
      expect(screen.getByText("failed")).toBeTruthy();
      expect(reload).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it("is the same file in ExamLense and Workshopper, as is the ErrorBoundary", () => {
    const read = (path: string) => readFileSync(new URL(path, import.meta.url), "utf8").replace(/\r\n/g, "\n");
    const [page, boundary] = [read("./lazy-page.ts"), read("../components/ErrorBoundary.tsx")];
    const apps = "../../../../";
    expect(read(`${apps}examlense/client/src/lib/lazy-page.ts`)).toBe(page);
    expect(read(`${apps}workshopper/client/src/lib/lazy-page.ts`)).toBe(page);
    expect(read(`${apps}examlense/client/src/components/shared/chrome/ErrorBoundary.tsx`)).toBe(boundary);
    expect(read(`${apps}workshopper/client/src/components/ErrorBoundary.tsx`)).toBe(boundary);
  });
});
