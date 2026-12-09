/** Imprint and privacy policy live on the landing page and must be reachable from every page. */
export const LegalLinks = () => (
  <footer className="border-t border-hestia-border">
    <nav
      aria-label="Rechtliches"
      className="mx-auto flex w-full max-w-[1280px] gap-hestia-4 px-hestia-5 py-hestia-2 text-xs text-hestia-text-muted"
    >
      <a href="/#/impressum" className="hover:text-hestia-text">Impressum</a>
      <a href="/#/datenschutz" className="hover:text-hestia-text">Datenschutz</a>
    </nav>
  </footer>
);
