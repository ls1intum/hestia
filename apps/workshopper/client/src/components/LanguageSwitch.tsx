import { useI18n } from "@/hooks/use-language";
import type { Language } from "@/i18n";

const LANGUAGES: { code: Language; label: string }[] = [
  { code: "de", label: "DE" },
  { code: "en", label: "EN" },
];

/** DE/EN switch, styled like the landing page's; sits next to the dark-mode toggle. */
export function LanguageSwitch({ className = "" }: { className?: string }) {
  const { t, language, setLanguage } = useI18n();
  return (
    <div
      role="group"
      aria-label={t.common.languageGroup}
      className={`flex shrink-0 items-center gap-0.5 rounded-full border border-border p-0.5 ${className}`}
    >
      {LANGUAGES.map(({ code, label }) => {
        const active = language === code;
        return (
          <button
            key={code}
            type="button"
            onClick={() => setLanguage(code)}
            aria-pressed={active}
            className={`rounded-full px-2 py-0.5 font-mono text-[11px] transition-colors ${
              active ? "bg-primary-muted font-semibold text-primary" : "text-muted-foreground hover:text-foreground"
            }`}
          >
            {label}
          </button>
        );
      })}
    </div>
  );
}
