import { useMutation, useQueryClient } from "@tanstack/react-query";
import { api, type ExtractionStatus } from "../../api/client.ts";
import Button from "../Button.tsx";
import { useI18n } from "../../hooks/use-language.tsx";

/**
 * A failed run: what failed, and a retry. A run that failed only while building the tree, with its
 * goals already saved, retries just the tree.
 */
export function RunFailure({
  status,
  error,
  courseId,
  onClose,
}: {
  status?: ExtractionStatus;
  error?: string | null;
  courseId?: string | null;
  onClose: () => void;
}) {
  const { t } = useI18n();
  const tf = t.extraction.failure;
  const queryClient = useQueryClient();
  const treeOnlyRetry = status?.status === "FAILED"
    && status.phase === "SYNTHESIZING"
    && (status.summary?.goalsCreated ?? 0) > 0
    && (status.failedSessions ?? 0) === 0;

  const retryMutation = useMutation({
    mutationFn: async () => {
      if (courseId == null) throw new Error(tf.courseUnavailable);
      const result = treeOnlyRetry
        ? await api.POST("/api/courses/{courseId}/competency-tree", {
            params: { path: { courseId }, query: { force: false } },
          })
        : await api.POST("/api/courses/{courseId}/extract", {
            params: { path: { courseId }, query: { force: true } },
          });
      if (result.error || !result.data) {
        throw new Error(
          result.response.status === 409
            ? tf.alreadyRunning
            : treeOnlyRetry
              ? tf.treeRetryFailed
              : tf.restartFailed,
      );
    }
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["extract-status", courseId] });
      await queryClient.invalidateQueries({ queryKey: ["extraction-current"] });
      await queryClient.invalidateQueries({ queryKey: ["course", courseId] });
      await queryClient.invalidateQueries({ queryKey: ["courses"] });
      await queryClient.invalidateQueries({ queryKey: ["goals", courseId] });
    },
  });
  const failedSessions = status?.failedSessions ?? 0;
  const failedSessionNames = status?.failedSessionNames ?? [];

  return (
    <div className="flex flex-col gap-4 rounded-xl border border-hestia-border bg-hestia-surface p-4 shadow-sm">
      <div className="rounded-lg bg-[color-mix(in_srgb,var(--hestia-danger)_12%,var(--hestia-surface))] px-3 py-3 text-sm text-hestia-danger">
        <p className="font-medium">
          {failedSessions > 0
            ? tf.sessionsFailed(failedSessions)
            : error ?? tf.extractionFailed}
        </p>
        {failedSessionNames.length > 0 && (
          <ul className="mt-2 list-disc space-y-1 pl-5 text-xs">
            {failedSessionNames.map((name) => <li key={name}>{name}</li>)}
          </ul>
        )}
      </div>
      {retryMutation.isError && (
        <p className="text-sm text-hestia-danger">
          {(retryMutation.error as Error).message}
        </p>
      )}
      <div className="flex justify-end gap-2">
        <Button variant="neutral" className="h-9" onClick={onClose}>
          {t.common.close}
        </Button>
        <Button
          className="h-9"
          onClick={() => retryMutation.mutate()}
          disabled={retryMutation.isPending || courseId == null}
        >
          {retryMutation.isPending
            ? treeOnlyRetry ? tf.rebuildingTree : tf.retrying
            : treeOnlyRetry ? tf.retryTree : tf.retryExtraction}
        </Button>
      </div>
    </div>
  );
}
