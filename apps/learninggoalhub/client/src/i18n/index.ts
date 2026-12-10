import { de, type Dictionary } from "./de.ts";
import { en } from "./en.ts";
import { getLanguage, type Language } from "./language.ts";

export type { Dictionary, Language };
export { getLanguage, storeLanguage, LANGUAGE_STORAGE_KEY } from "./language.ts";

export const translations: Record<Language, Dictionary> = { de, en };

/**
 * The dictionary of the current language, for code outside components (labels in `lib/`, tables of
 * labels next to components). Components use `useI18n()`; App consumes the context, so everything
 * below it renders again when the language changes and picks up the new texts from here as well.
 * Read it at render time, never into a module-level constant.
 */
export function getT(): Dictionary {
  return translations[getLanguage()];
}

/** The locale for dates and numbers in the current language. */
export function getLocale(): string {
  return getLanguage() === "de" ? "de-DE" : "en-GB";
}
