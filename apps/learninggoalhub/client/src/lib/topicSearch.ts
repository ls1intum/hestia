import { api } from "../api/client.ts";
import type { LearningGoal, Schemas } from "../api/client.ts";
import { getT } from "../i18n/index.ts";

export type PagePlan = Schemas["PagePlan"];
export type PageRange = Schemas["PageRange"];
export type TopicProposal = Schemas["ProposalResponse"];
export type ProposedSkill = Schemas["ProposedSkill"];
export type ProposedSubSkill = Schemas["ProposedSubSkill"];

/** The server's `{code, message}` reason for a failed call, falling back to `fallback`. */
function reason(error: unknown, fallback: string): string {
  const message = (error as { message?: unknown } | undefined)?.message;
  return typeof message === "string" && message !== "" ? message : fallback;
}

/** Proposes the page runs of the course's documents that mention `text`. */
export async function findTopicPages(courseId: string, text: string): Promise<PagePlan> {
  const result = await api.POST("/api/courses/{courseId}/learning-goals/topic-search/pages", {
    params: { path: { courseId } },
    body: { text },
  });
  if (!result.data) throw new Error(getT().map.topicSearch.searchFailed);
  return result.data;
}

/** Reads the chosen pages into a proposal the server holds for thirty minutes. */
export async function readTopicPages(
  courseId: string,
  text: string,
  ranges: PageRange[],
): Promise<TopicProposal> {
  const result = await api.POST("/api/courses/{courseId}/learning-goals/topic-search", {
    params: { path: { courseId } },
    body: { text, ranges },
  });
  if (!result.data) {
    throw new Error(reason(result.error, getT().map.topicSearch.readFailed));
  }
  return result.data;
}

/** Creates the topic with the sub-skills kept from the proposal. */
export async function createTopicFromSlides(
  courseId: string,
  proposalId: string,
  subSkillKeys: string[],
): Promise<LearningGoal> {
  const result = await api.POST(
    "/api/courses/{courseId}/learning-goals/topic-search/{proposalId}",
    { params: { path: { courseId, proposalId } }, body: { subSkillKeys } },
  );
  if (!result.data) {
    const status = result.response.status;
    const texts = getT().map.topicSearch;
    throw new Error(
      status === 404
        ? texts.expired
        : status === 409
          ? texts.duplicateTopic
          : reason(result.error, texts.createFailed),
    );
  }
  return result.data;
}
