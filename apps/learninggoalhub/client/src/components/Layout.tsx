import { Link } from "react-router-dom";
import type { ReactNode } from "react";
import { useTheme } from "../theme/context.ts";
import ThemeToggle from "./ThemeToggle.tsx";
import LanguageSwitch from "./LanguageSwitch.tsx";
import { useI18n } from "../hooks/use-language.tsx";
import wordmarkLight from "../assets/logos/wordmark-light.svg";
import wordmarkDark from "../assets/logos/wordmark-dark.svg";

/** App shell: HESTIA top nav (logo, language switch, theme toggle) over per-view page containers. */
export default function Layout({ children }: { children: ReactNode }) {
  const { resolved } = useTheme();
  const { t } = useI18n();
  // Transparent logo variants are named for the background they sit on (light bg / dark bg).
  const wordmark = resolved === "dark" ? wordmarkDark : wordmarkLight;

  return (
    <div className="min-h-screen bg-hestia-bg text-hestia-text">
      <header className="border-b border-hestia-border bg-hestia-surface">
        <div className="mx-auto flex max-w-5xl items-center justify-between gap-3 px-6 py-3">
          <Link to="/" className="flex items-center gap-3" aria-label={t.common.home}>
            {/* min 120px wide per the styleguide; the wordmark is ~2.6:1, so height follows width. */}
            <img src={wordmark} alt="HESTIA" className="h-12 w-auto min-w-[120px]" />
            <span className="rounded-full bg-hestia-primary-muted px-2 py-0.5 text-xs font-semibold text-hestia-primary">
              LearningGoalHub
            </span>
          </Link>
          <div className="flex items-center gap-2">
            <LanguageSwitch />
            <ThemeToggle />
          </div>
        </div>
      </header>
      {/* Less air above the page than below it: the views that fill the window start higher. */}
      <main className="mx-auto px-6 pb-8 pt-5">{children}</main>
      {/* Imprint and privacy policy live on the landing page and must be reachable from every page. */}
      <footer className="border-t border-hestia-border">
        <nav aria-label={t.common.legal} className="mx-auto flex max-w-5xl gap-4 px-6 py-3 text-xs text-hestia-text-muted">
          <a href="/#/impressum" className="hover:text-hestia-text">{t.common.imprint}</a>
          <a href="/#/datenschutz" className="hover:text-hestia-text">{t.common.privacy}</a>
        </nav>
      </footer>
    </div>
  );
}
