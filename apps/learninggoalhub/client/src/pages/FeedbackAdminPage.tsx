import { useState } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import Button from "../components/Button.tsx";
import { useI18n } from "../hooks/use-language.tsx";
import { getLocale } from "../i18n/index.ts";
import {
  FeedbackError,
  listFeedback,
  setFeedbackStatus,
  type FeedbackReport,
  type FeedbackStatus,
} from "../lib/feedback.ts";

const TOOL_LABEL: Record<FeedbackReport["tool"], string> = {
  EXAMLENSE: "ExamLense",
  LEARNINGGOALHUB: "LearningGoalHub",
  WORKSHOPPER: "Workshopper",
};

/**
 * The reports of the feedback button from all three tools, for platform admins: filter by status and
 * close a report. Closing removes the contact e-mail, so answer first. Public issues are written by
 * hand, without personal data.
 */
export default function FeedbackAdminPage() {
  const { t } = useI18n();
  const tf = t.intake.feedbackAdmin;
  const statusLabel: Record<FeedbackStatus, string> = { NEW: tf.statusNew, DONE: tf.statusDone, REJECTED: tf.statusRejected };
  const [filter, setFilter] = useState<FeedbackStatus | null>("NEW");
  const queryClient = useQueryClient();
  const reports = useQuery({
    queryKey: ["feedback", filter],
    queryFn: () => listFeedback(filter),
    retry: false,
  });
  const change = useMutation({
    mutationFn: ({ id, status }: { id: string; status: FeedbackStatus }) => setFeedbackStatus(id, status),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["feedback"] }),
  });

  if (reports.error instanceof FeedbackError && reports.error.status === 403) {
    return (
      <div className="mx-auto max-w-5xl py-12">
        <h1 className="mb-2 text-2xl">{tf.title}</h1>
        <p className="text-sm text-hestia-text-muted">{tf.adminsOnly}</p>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-5xl">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl">{tf.title}</h1>
        <label className="flex items-center gap-2 text-sm">
          {tf.status}
          <select
            value={filter ?? ""}
            onChange={(e) => setFilter((e.target.value || null) as FeedbackStatus | null)}
            className="rounded-md border border-hestia-border bg-hestia-surface px-2 py-1"
          >
            <option value="NEW">{tf.statusNew}</option>
            <option value="DONE">{tf.statusDone}</option>
            <option value="REJECTED">{tf.statusRejected}</option>
            <option value="">{tf.all}</option>
          </select>
        </label>
      </div>
      {reports.isPending && <p className="text-sm text-hestia-text-muted">{tf.loading}</p>}
      {reports.isError && <p className="text-sm text-hestia-danger">{tf.loadFailed}</p>}
      {change.isError && <p className="mb-3 text-sm text-hestia-danger">{tf.changeFailed}</p>}
      {reports.data?.length === 0 && <p className="text-sm text-hestia-text-muted">{tf.empty}</p>}
      <ul className="space-y-3">
        {reports.data?.map((report) => (
          <li key={report.id} className="rounded-lg border border-hestia-border bg-hestia-surface p-4">
            <div className="mb-2 flex flex-wrap items-center gap-2 text-xs text-hestia-text-muted">
              <span className="rounded-full bg-hestia-primary-muted px-2 py-0.5 font-semibold text-hestia-primary">
                {report.kind === "BUG" ? tf.bug : tf.wish}
              </span>
              <span>{TOOL_LABEL[report.tool]}</span>
              <span>{new Date(report.createdAt).toLocaleString(getLocale())}</span>
              <span>· {statusLabel[report.status]}</span>
            </div>
            <p className="mb-3 whitespace-pre-wrap text-sm">{report.text}</p>
            <dl className="mb-3 grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-xs text-hestia-text-muted">
              <dt>{tf.page}</dt>
              <dd className="break-all">{report.page ?? "–"}</dd>
              <dt>{tf.course}</dt>
              <dd className="break-all">
                {report.courseId && report.tool === "LEARNINGGOALHUB" ? (
                  <Link to={`/courses/${report.courseId}`} className="text-hestia-primary hover:underline">
                    {report.courseId}
                  </Link>
                ) : (
                  (report.courseId ?? "–")
                )}
              </dd>
              <dt>{tf.browser}</dt>
              <dd className="break-all">{report.userAgent ?? "–"}</dd>
              <dt>{tf.email}</dt>
              <dd className="break-all">
                {report.contactEmail ? (
                  <>
                    <a href={`mailto:${encodeURIComponent(report.contactEmail)}`} className="text-hestia-primary hover:underline">
                      {report.contactEmail}
                    </a>{" "}
                    {tf.emailDeleted}
                  </>
                ) : (
                  "–"
                )}
              </dd>
            </dl>
            <div className="flex flex-wrap gap-2">
              {report.status === "NEW" ? (
                <>
                  <Button
                    size="sm"
                    disabled={change.isPending}
                    onClick={() => change.mutate({ id: report.id, status: "DONE" })}
                  >
                    {tf.done}
                  </Button>
                  <Button
                    size="sm"
                    variant="neutral"
                    disabled={change.isPending}
                    onClick={() => change.mutate({ id: report.id, status: "REJECTED" })}
                  >
                    {tf.reject}
                  </Button>
                </>
              ) : (
                <Button
                  size="sm"
                  variant="neutral"
                  disabled={change.isPending}
                  onClick={() => change.mutate({ id: report.id, status: "NEW" })}
                >
                  {tf.reopen}
                </Button>
              )}
            </div>
          </li>
        ))}
      </ul>
    </div>
  );
}
