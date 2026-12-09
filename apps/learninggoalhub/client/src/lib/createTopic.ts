import { api } from "../api/client.ts";
import type { LearningGoal } from "../api/client.ts";
import { getT } from "../i18n/index.ts";

/**
 * Creates a topic an instructor named. By default only the topic itself is created; with
 * `generate`, an AI also writes skills, sub-skills and knowledge beneath it, without sources.
 * Shared by the table and the review so both report the same errors.
 */
export async function createTopic(
  courseId: string,
  text: string,
  generate: boolean,
): Promise<LearningGoal> {
  const result = generate
    ? await api.POST("/api/courses/{courseId}/learning-goals/terminal/generated", {
        params: { path: { courseId } },
        body: { text },
      })
    : await api.POST("/api/courses/{courseId}/learning-goals/terminal", {
        params: { path: { courseId } },
        body: { text },
      });
  if (!result.data) {
    const t = getT().courses.topics;
    throw new Error(
      result.response.status === 409 ? t.duplicate : generate ? t.generateFailed : t.addFailed,
    );
  }
  return result.data;
}
