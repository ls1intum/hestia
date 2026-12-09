import type { Dictionary } from "./de";
import { commonEn } from "./sections/common";
import { appEn } from "./sections/app";
import { dashboardEn } from "./sections/dashboard";
import { formsEn } from "./sections/forms";
import { timetableEn } from "./sections/timetable";

/** English dictionary. Typed as `Dictionary`, so a missing or extra key fails the type check. */
export const en: Dictionary = {
  common: commonEn,
  app: appEn,
  dashboard: dashboardEn,
  forms: formsEn,
  timetable: timetableEn,
};
