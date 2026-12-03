import { useState } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import Button from "../components/Button.tsx";
import {
  FeedbackError,
  listFeedback,
  setFeedbackStatus,
  type FeedbackReport,
  type FeedbackStatus,
} from "../lib/feedback.ts";

const STATUS_LABEL: Record<FeedbackStatus, string> = { NEW: "Neu", DONE: "Erledigt", REJECTED: "Abgelehnt" };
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
        <h1 className="mb-2 text-2xl">Rückmeldungen</h1>
        <p className="text-sm text-hestia-text-muted">Diese Seite ist nur für Plattform-Admins.</p>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-5xl">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl">Rückmeldungen</h1>
        <label className="flex items-center gap-2 text-sm">
          Status
          <select
            value={filter ?? ""}
            onChange={(e) => setFilter((e.target.value || null) as FeedbackStatus | null)}
            className="rounded-md border border-hestia-border bg-hestia-surface px-2 py-1"
          >
            <option value="NEW">Neu</option>
            <option value="DONE">Erledigt</option>
            <option value="REJECTED">Abgelehnt</option>
            <option value="">Alle</option>
          </select>
        </label>
      </div>
      {reports.isPending && <p className="text-sm text-hestia-text-muted">Lädt …</p>}
      {reports.isError && <p className="text-sm text-hestia-danger">Die Liste konnte nicht geladen werden.</p>}
      {change.isError && <p className="mb-3 text-sm text-hestia-danger">Der Status konnte nicht geändert werden.</p>}
      {reports.data?.length === 0 && <p className="text-sm text-hestia-text-muted">Keine Rückmeldungen.</p>}
      <ul className="space-y-3">
        {reports.data?.map((report) => (
          <li key={report.id} className="rounded-lg border border-hestia-border bg-hestia-surface p-4">
            <div className="mb-2 flex flex-wrap items-center gap-2 text-xs text-hestia-text-muted">
              <span className="rounded-full bg-hestia-primary-muted px-2 py-0.5 font-semibold text-hestia-primary">
                {report.kind === "BUG" ? "Fehler" : "Wunsch"}
              </span>
              <span>{TOOL_LABEL[report.tool]}</span>
              <span>{new Date(report.createdAt).toLocaleString("de-DE")}</span>
              <span>· {STATUS_LABEL[report.status]}</span>
            </div>
            <p className="mb-3 whitespace-pre-wrap text-sm">{report.text}</p>
            <dl className="mb-3 grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-xs text-hestia-text-muted">
              <dt>Seite</dt>
              <dd className="break-all">{report.page ?? "–"}</dd>
              <dt>Kurs</dt>
              <dd className="break-all">
                {report.courseId && report.tool === "LEARNINGGOALHUB" ? (
                  <Link to={`/courses/${report.courseId}`} className="text-hestia-primary hover:underline">
                    {report.courseId}
                  </Link>
                ) : (
                  (report.courseId ?? "–")
                )}
              </dd>
              <dt>Browser</dt>
              <dd className="break-all">{report.userAgent ?? "–"}</dd>
              <dt>E-Mail</dt>
              <dd className="break-all">
                {report.contactEmail ? (
                  <>
                    <a href={`mailto:${encodeURIComponent(report.contactEmail)}`} className="text-hestia-primary hover:underline">
                      {report.contactEmail}
                    </a>{" "}
                    (wird beim Schließen gelöscht)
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
                    Erledigt
                  </Button>
                  <Button
                    size="sm"
                    variant="neutral"
                    disabled={change.isPending}
                    onClick={() => change.mutate({ id: report.id, status: "REJECTED" })}
                  >
                    Ablehnen
                  </Button>
                </>
              ) : (
                <Button
                  size="sm"
                  variant="neutral"
                  disabled={change.isPending}
                  onClick={() => change.mutate({ id: report.id, status: "NEW" })}
                >
                  Wieder öffnen
                </Button>
              )}
            </div>
          </li>
        ))}
      </ul>
    </div>
  );
}
