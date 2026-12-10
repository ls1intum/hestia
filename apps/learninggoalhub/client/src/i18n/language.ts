/**
 * The UI language, kept outside React so plain modules (labels in `lib/`, toasts in hooks) can
 * read it too. German is the default; the choice is stored under the landing page's key, so a
 * language picked there carries over.
 */
export type Language = "de" | "en";

export const LANGUAGE_STORAGE_KEY = "hestia-language";

function storedLanguage(): Language {
  try {
    const stored = globalThis.localStorage?.getItem(LANGUAGE_STORAGE_KEY);
    if (stored === "de" || stored === "en") return stored;
  } catch {
    /* no storage (tests, privacy mode): use the default */
  }
  return "de";
}

let current: Language = storedLanguage();

export function getLanguage(): Language {
  return current;
}

/** Sets the language for plain modules and stores it; React re-renders through `LanguageProvider`. */
export function storeLanguage(lang: Language): void {
  current = lang;
  try {
    globalThis.localStorage?.setItem(LANGUAGE_STORAGE_KEY, lang);
  } catch {
    /* ignore */
  }
}
