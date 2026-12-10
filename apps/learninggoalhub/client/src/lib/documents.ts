import type { DocumentResponse } from "../api/client.ts";
import { getT } from "../i18n/index.ts";

/** Lecture or exercise, chosen at upload. Documents uploaded before the choice have none. */
export type DocumentKind = NonNullable<DocumentResponse["kind"]>;

/** Getters, so each read follows the current language. */
export const DOCUMENT_KIND_LABEL: Record<DocumentKind, string> = {
  get LECTURE() {
    return getT().goals.documentKind.LECTURE;
  },
  get EXERCISE() {
    return getT().goals.documentKind.EXERCISE;
  },
};
