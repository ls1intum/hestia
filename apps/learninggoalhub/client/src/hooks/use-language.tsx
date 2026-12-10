import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import { getT, translations, getLanguage, storeLanguage, type Dictionary, type Language } from "../i18n/index.ts";

type LanguageContextValue = {
  language: Language;
  setLanguage: (lang: Language) => void;
  /** The dictionary of the current language. */
  t: Dictionary;
};

const LanguageContext = createContext<LanguageContextValue | null>(null);

/** Language state, synced with the `lang` attribute of <html> and stored like on the landing page. */
export function LanguageProvider({ children }: { children: ReactNode }) {
  const [language, setLanguageState] = useState<Language>(getLanguage);

  useEffect(() => {
    document.documentElement.lang = language;
  }, [language]);

  const setLanguage = useCallback((lang: Language) => {
    storeLanguage(lang);
    setLanguageState(lang);
  }, []);

  return (
    <LanguageContext.Provider value={{ language, setLanguage, t: translations[language] }}>
      {children}
    </LanguageContext.Provider>
  );
}

/**
 * The current language and its dictionary. Outside a `LanguageProvider` (component tests render
 * single components) it falls back to the stored language, German by default.
 */
export function useI18n(): LanguageContextValue {
  const ctx = useContext(LanguageContext);
  return ctx ?? { language: getLanguage(), setLanguage: storeLanguage, t: getT() };
}
