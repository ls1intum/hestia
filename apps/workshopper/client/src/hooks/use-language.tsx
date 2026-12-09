import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import { translations, getLanguage, storeLanguage, type Dictionary, type Language } from "@/i18n";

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

export function useI18n(): LanguageContextValue {
  const ctx = useContext(LanguageContext);
  if (!ctx) throw new Error("useI18n must be used within LanguageProvider");
  return ctx;
}
