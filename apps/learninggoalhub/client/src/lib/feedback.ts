import { API_PREFIX, csrfHeaders } from "../api/client.ts";

/**
 * The reports of the feedback button (core, `/core/api/feedback`), for platform admins. Core's API
 * is not part of this client's OpenAPI snapshot (materials only), so the types are written here.
 */
const FEEDBACK_API = `${API_PREFIX}/core/api/feedback`;

export type FeedbackStatus = "NEW" | "DONE" | "REJECTED";

export interface FeedbackReport {
  id: string;
  kind: "WISH" | "BUG";
  text: string;
  tool: "EXAMLENSE" | "LEARNINGGOALHUB" | "WORKSHOPPER";
  page: string | null;
  courseId: string | null;
  userAgent: string | null;
  /** Removed once the report is closed. */
  contactEmail: string | null;
  status: FeedbackStatus;
  createdAt: string;
}

export class FeedbackError extends Error {
  constructor(readonly status: number) {
    super(`HTTP ${status}`);
  }
}

async function request<T>(url: string, method = "GET", body?: unknown): Promise<T> {
  const response = await fetch(url, {
    method,
    credentials: "same-origin",
    headers: {
      ...csrfHeaders(method),
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) throw new FeedbackError(response.status);
  return (await response.json()) as T;
}

export const listFeedback = (status: FeedbackStatus | null) =>
  request<FeedbackReport[]>(status ? `${FEEDBACK_API}?status=${status}` : FEEDBACK_API);

export const setFeedbackStatus = (id: string, status: FeedbackStatus) =>
  request<FeedbackReport>(`${FEEDBACK_API}/${encodeURIComponent(id)}`, "PATCH", { status });
