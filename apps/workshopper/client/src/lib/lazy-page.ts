import { lazy, type ComponentType } from "react";

const RELOADED_AT = "hestia:chunk-reload";

/**
 * A page in its own chunk, so the first view does not download the others. `preload` fetches the
 * chunk ahead of time (see preloadWhenIdle).
 *
 * After a deploy an open tab still names the old, content-hashed chunks, which are gone. Loading
 * the tab again fetches the new ones; at most once in 10 s, so a server that is really down
 * surfaces as an error instead of a reload loop. The ErrorBoundary around the pages shows it.
 */
// eslint-disable-next-line @typescript-eslint/no-explicit-any -- a component with any props
export function lazyPage<T extends ComponentType<any>>(load: () => Promise<{ default: T }>) {
  const page = lazy(() =>
    load().catch((error: unknown) => {
      const last = Number(sessionStorage.getItem(RELOADED_AT) ?? 0);
      if (Date.now() - last < 10_000) throw error;
      sessionStorage.setItem(RELOADED_AT, String(Date.now()));
      window.location.reload();
      // Keep the fallback until the reload. If the user stops it (unsaved input), show the error.
      return new Promise<{ default: T }>((_, reject) => setTimeout(() => reject(error), 10_000));
    }),
  );
  return Object.assign(page, { preload: load });
}

/** Fetches the chunks once the browser is idle, so opening those pages needs no download. */
export function preloadWhenIdle(pages: { preload: () => Promise<unknown> }[]): void {
  const run = () => pages.forEach((page) => void page.preload().catch(() => {}));
  // Safari has no requestIdleCallback.
  if ("requestIdleCallback" in window) window.requestIdleCallback(run, { timeout: 3000 });
  else setTimeout(run, 1000);
}
