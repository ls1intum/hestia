import type { AlignmentReview } from "./workshop-generator";
import { getT } from "@/i18n";

export function reviewReasonLabel(reason: string | undefined | null): string {
  const t = getT().app.reviews;
  return reason === "GOAL_REMOVED" ? t.goalRemoved : t.goalChanged;
}

/** What the linked object is, by module and link type, when its module gives no name. */
export function reviewTargetKind(review: Pick<AlignmentReview, "module" | "targetType">): string {
  const t = getT().app.reviews;
  if (review.module === "TEACHING" || review.targetType === "SESSION") return t.session;
  if (review.module === "ASSESSMENT" || review.targetType === "TASK") return t.examTask;
  if (review.module === "MATERIALS" || review.targetType === "DOCUMENT") return t.document;
  return t.item;
}

/** The target's name as its module gave it, with the kind as prefix or as fallback. */
export function reviewTargetName(review: Pick<AlignmentReview, "module" | "targetType" | "targetLabel">): string {
  const kind = reviewTargetKind(review);
  const label = review.targetLabel?.trim();
  return label ? `${kind}: ${label}` : kind;
}
