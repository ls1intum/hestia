import { API_PREFIX, api, csrfHeaders } from "../api/client.ts";
import type { Schemas } from "../api/client.ts";
import { requestError } from "./requestError.ts";

export type IntakeTerms = Schemas["TermsResponse"];
export type IntakeMe = Schemas["MeResponse"];
export type IntakeSubmission = Schemas["SubmissionResponse"];
export type IntakeFile = Schemas["FileResponse"];

/** The first step of the workflow; the login sends people back here. */
export const INTAKE_PATH = "/start";
const RETURN_KEY = "lgh:returnTo";

export const ACCEPTED_EXTENSIONS = [".pdf", ".pptx", ".ppt", ".docx", ".doc", ".xlsx", ".odt", ".odp", ".zip", ".txt", ".md", ".tex"];
export const MAX_FILES = 10;
export const MAX_FILE_BYTES = 50 * 1024 * 1024;
/** Spring's `max-request-size` and nginx's `client_max_body_size`; a larger request answers 413. */
export const MAX_TOTAL_BYTES = 200 * 1024 * 1024;
/** Spring and nginx count the whole body, so the multipart headers and form fields need room too. */
const MULTIPART_RESERVE_BYTES = 1024 * 1024;

export async function fetchTerms(): Promise<IntakeTerms> {
  const result = await api.GET("/api/intake/terms");
  if (!result.data) throw requestError("Die Nutzungsbedingungen konnten nicht geladen werden.", result);
  return result.data;
}

export async function fetchMe(): Promise<IntakeMe> {
  const result = await api.GET("/api/intake/me");
  if (!result.data) throw requestError("Die Anmeldung konnte nicht geprüft werden.", result);
  return result.data;
}

export async function fetchMine(): Promise<IntakeSubmission[]> {
  const result = await api.GET("/api/intake/submissions");
  if (!result.data) throw requestError("Ihre Einreichungen konnten nicht geladen werden.", result);
  return result.data;
}

export interface SubmissionForm {
  terms: IntakeTerms;
  files: File[];
  confirmedTerms: boolean;
  consentResearch: boolean;
  consentReplicationPackage: boolean;
  courseTitle: string;
  contactEmail: string;
  note: string;
}

/** Multipart upload; openapi-fetch does not build multipart bodies, so this uses fetch directly. */
export async function submit(form: SubmissionForm): Promise<IntakeSubmission> {
  const body = new FormData();
  for (const file of form.files) body.append("files", file);
  body.append("termsVersion", form.terms.version ?? "");
  body.append("termsSha256", form.terms.sha256 ?? "");
  body.append("confirmedTerms", String(form.confirmedTerms));
  body.append("consentResearch", String(form.consentResearch));
  body.append("consentReplicationPackage", String(form.consentReplicationPackage));
  if (form.courseTitle.trim()) body.append("courseTitle", form.courseTitle.trim());
  if (form.contactEmail.trim()) body.append("contactEmail", form.contactEmail.trim());
  if (form.note.trim()) body.append("note", form.note.trim());

  const response = await fetch(`${API_PREFIX}/api/intake/submissions`, {
    method: "POST",
    body,
    credentials: "same-origin",
    headers: csrfHeaders("POST"),
  });
  if (response.status === 401) {
    window.dispatchEvent(new CustomEvent("lgh:unauthorized"));
  }
  if (!response.ok) {
    let error: unknown;
    try {
      error = await response.json();
    } catch {
      error = undefined;
    }
    // For these two the client's text says everything; the server's English reason would repeat it.
    if (response.status === 413 || response.status === 429) throw new Error(uploadFailure(response.status));
    throw requestError(uploadFailure(response.status), { error, response });
  }
  return (await response.json()) as IntakeSubmission;
}

/** Why the chosen files cannot be uploaded, or null when they can. */
export function fileSelectionError(files: File[]): string | null {
  const wrongType = files.find((f) => !hasAcceptedExtension(f.name));
  if (wrongType) return `Dieser Dateityp wird nicht angenommen: ${wrongType.name}`;
  const tooLarge = files.find((f) => f.size > MAX_FILE_BYTES);
  if (tooLarge) return `Diese Datei ist größer als 50 MB: ${tooLarge.name}`;
  if (files.length > MAX_FILES) return `Höchstens ${MAX_FILES} Dateien auf einmal.`;
  const total = files.reduce((sum, f) => sum + f.size, 0);
  if (total > MAX_TOTAL_BYTES - MULTIPART_RESERVE_BYTES) {
    return `Zusammen sind die Dateien ${formatBytes(total)} groß, höchstens 200 MB pro Upload sind möglich. Bitte laden Sie einen Teil in einem zweiten Durchgang hoch.`;
  }
  return null;
}

export function uploadFailure(status: number): string {
  switch (status) {
    case 409:
      return "Die Nutzungsbedingungen haben sich geändert. Bitte laden Sie die Seite neu.";
    case 413:
      return "Der Upload ist zu groß: höchstens 50 MB je Datei und 200 MB insgesamt. Bitte laden Sie einen Teil in einem zweiten Durchgang hoch.";
    case 415:
      return "Ein Dateityp wird nicht angenommen.";
    case 429:
      return "Sie haben in den letzten 24 Stunden schon die höchste Zahl an Uploads erreicht. Bitte versuchen Sie es später wieder.";
    default:
      return "Das Hochladen ist fehlgeschlagen.";
  }
}

/** Remembers to come back to the intake after the SAML round trip, which always lands on "/". */
export function rememberReturn(path: string): void {
  try {
    sessionStorage.setItem(RETURN_KEY, path);
  } catch {
    // Storage blocked: the user lands on the start page instead.
  }
}

export function takeReturn(): string | null {
  try {
    const path = sessionStorage.getItem(RETURN_KEY);
    sessionStorage.removeItem(RETURN_KEY);
    return path;
  } catch {
    return null;
  }
}

export function formatBytes(bytes: number | undefined): string {
  if (bytes == null) return "";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function hasAcceptedExtension(name: string): boolean {
  const lower = name.toLowerCase();
  return ACCEPTED_EXTENSIONS.some((extension) => lower.endsWith(extension));
}

export function formatDate(iso: string | undefined): string {
  if (!iso) return "";
  return new Date(iso).toLocaleString("de-DE", { dateStyle: "medium", timeStyle: "short" });
}
