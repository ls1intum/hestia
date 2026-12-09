import { de, type Dictionary } from "./de";
import { en } from "./en";
import { getLanguage, type Language } from "./language";

export type { Dictionary, Language };
export { getLanguage, storeLanguage, LANGUAGE_STORAGE_KEY } from "./language";

export const translations: Record<Language, Dictionary> = { de, en };

/**
 * The dictionary of the current language, for code outside components (labels in `lib/`, toasts
 * in hooks). Components use `useI18n()`; App consumes the context, so everything below it renders
 * again when the language changes and picks up the new texts from here as well.
 */
export function getT(): Dictionary {
  return translations[getLanguage()];
}
