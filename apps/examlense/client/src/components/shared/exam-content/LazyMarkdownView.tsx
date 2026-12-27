import { Suspense } from "react";
import { lazyPage } from "@/lib/lazy-page";

const Markdown = lazyPage(() => import("./MarkdownView").then((m) => ({ default: m.MarkdownView })));

/** Fetches the Markdown renderer. Await it before showing a text the user has to agree to. */
// eslint-disable-next-line react-refresh/only-export-components
export const loadMarkdownView = Markdown.preload;

/**
 * MarkdownView for dialogs that sit in the main bundle but rarely open: Markdown and KaTeX load
 * with the first use instead of with the start page.
 */
export const LazyMarkdownView = (props: { content: string; className?: string }) => (
  <Suspense fallback={null}>
    <Markdown {...props} />
  </Suspense>
);
