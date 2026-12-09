import { useI18n } from "@/hooks/use-language";

/**
 * Imprint and privacy policy live on the landing page and must be reachable from every page.
 * Left-aligned, so it never sits under the fixed feedback button at the bottom right.
 */
export function LegalFooter() {
  const { t } = useI18n();
  return (
    <footer className="border-t border-border/50">
      <nav aria-label={t.common.legal} className="mx-auto flex max-w-7xl gap-4 px-4 py-3 text-xs text-muted-foreground sm:px-6">
        <a href="/#/impressum" className="hover:text-foreground">{t.common.imprint}</a>
        <a href="/#/datenschutz" className="hover:text-foreground">{t.common.privacy}</a>
      </nav>
    </footer>
  );
}
