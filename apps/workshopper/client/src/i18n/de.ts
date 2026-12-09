import { commonDe } from "./sections/common";
import { appDe } from "./sections/app";
import { dashboardDe } from "./sections/dashboard";
import { formsDe } from "./sections/forms";
import { timetableDe } from "./sections/timetable";

/**
 * German dictionary, the source of the translation shape (German is the default language).
 * Each part of the client keeps its texts in `sections/`, with the English next to the German.
 */
export const de = {
  common: commonDe,
  app: appDe,
  dashboard: dashboardDe,
  forms: formsDe,
  timetable: timetableDe,
};

/** The translation shape every language dictionary must satisfy. */
export type Dictionary = typeof de;
