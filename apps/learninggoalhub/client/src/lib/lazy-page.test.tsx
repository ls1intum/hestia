// @vitest-environment jsdom
import "../test/dom.ts";
import { Component, Suspense, type ReactNode } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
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
    render(<ErrorCatcher><Suspense fallback="loading"><Second /></Suspense></ErrorCatcher>);
    expect(await screen.findByText("failed: 404")).toBeTruthy();
    expect(reload).toHaveBeenCalledTimes(1);
  });
});

class ErrorCatcher extends Component<{ children: ReactNode }, { message?: string }> {
  state: { message?: string } = {};
  static getDerivedStateFromError(error: Error) {
    return { message: error.message };
  }
  render() {
    return this.state.message ? `failed: ${this.state.message}` : this.props.children;
  }
}
