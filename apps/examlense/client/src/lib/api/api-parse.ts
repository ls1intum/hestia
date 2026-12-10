/**
 * Frontend helper for the Spring Boot `parse-exam-pdf` endpoint.
 *
 * The backend is now the only transport (Supabase is gone), so this always
 * routes to `POST /api/parse-exam-pdf`.
 */
import { apiRequest } from "@/lib/api/api-client";

export interface ParseExamArgs {
  examId: string;
  storagePath: string;
}

/**
 * Kick off PDF parsing for an exam. Resolves once the server has accepted
 * the request — actual extraction continues in the background and progress
 * is observed via the exam SSE stream.
 *
 * The parser model is chosen entirely by the backend (default Qwen 4 35B A3B on
 * TUM's Logos gateway, which has no fallback so the exam never moves to a
 * commercial provider), so the client never sends a model — it just triggers
 * the parse.
 */
export async function parseExamPdf(args: ParseExamArgs): Promise<void> {
  await apiRequest<{ ok: boolean }>("/api/parse-exam-pdf", {
    method: "POST",
    json: {
      exam_id: args.examId,
      storage_path: args.storagePath,
    },
  });
}
