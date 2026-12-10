import { useI18n } from "../hooks/use-language.tsx";
import type { Language } from "../i18n/index.ts";

const LANGUAGES: { code: Language; label: string }[] = [
  { code: "de", label: "DE" },
  { code: "en", label: "EN" },
];

/** DE/EN switch, styled like the landing page's and Workshopper's; sits next to the theme toggle. */
export default function LanguageSwitch() {
  const { t, language, setLanguage } = useI18n();
  return (
    <div
      role="group"
      aria-label={t.common.languageGroup}
      className="flex shrink-0 items-center gap-0.5 rounded-full border border-hestia-border p-0.5"
    >
      {LANGUAGES.map(({ code, label }) => {
        const active = language === code;
        return (
          <button
            key={code}
            type="button"
            lang={code}
            onClick={() => setLanguage(code)}
            aria-pressed={active}
            className={`rounded-full px-2 py-0.5 font-mono text-[11px] transition-colors ${
              active
                ? "bg-hestia-primary-muted font-semibold text-hestia-primary"
                : "text-hestia-text-muted hover:text-hestia-text"
            }`}
          >
            {label}
          </button>
        );
      })}
    </div>
  );
}
