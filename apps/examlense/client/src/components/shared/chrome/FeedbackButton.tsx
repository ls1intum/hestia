// Identical in the ExamLense, LearningGoalHub and Workshopper clients (there is no shared client
// library); change all three copies together. Only the class names come from the app.
import { useEffect, useRef, useState, type FormEvent } from "react";

export type FeedbackTool = "EXAMLENSE" | "LEARNINGGOALHUB" | "WORKSHOPPER";

/** The app's own styling for the parts of the button and dialog. */
export interface FeedbackClasses {
  button: string;
  panel: string;
  primary: string;
  secondary: string;
  input: string;
  muted: string;
  error: string;
}

const MAX_TEXT = 5000;

function xsrfToken(): string | undefined {
  const match = /(?:^|;\s*)XSRF-TOKEN=([^;]*)/.exec(document.cookie);
  return match ? decodeURIComponent(match[1]) : undefined;
}

/** Sends the report to core (`/core/api/feedback`, under the app's base path like its other core calls). */
async function sendFeedback(body: object): Promise<number> {
  const token = xsrfToken();
  const response = await fetch(`${import.meta.env.BASE_URL.replace(/\/$/, "")}/core/api/feedback`, {
    method: "POST",
    credentials: "same-origin",
    headers: { "Content-Type": "application/json", ...(token ? { "X-XSRF-TOKEN": token } : {}) },
    body: JSON.stringify(body),
  });
  return response.status;
}

/**
 * The feedback button shown on every page after login: a wish or a bug report with free text and an
 * optional contact e-mail. Tool, page (route without query string), course and browser go along
 * automatically; platform admins read the reports.
 */
export function FeedbackButton({
  tool,
  courseId,
  page,
  classes,
}: {
  tool: FeedbackTool;
  courseId?: string | null;
  /** Defaults to the browser's path; the query string is never sent. */
  page?: string;
  classes: FeedbackClasses;
}) {
  const [open, setOpen] = useState(false);
  const [kind, setKind] = useState<"WISH" | "BUG">("WISH");
  const [text, setText] = useState("");
  const [email, setEmail] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [sent, setSent] = useState(false);
  const textRef = useRef<HTMLTextAreaElement>(null);

  useEffect(() => {
    if (!open) return;
    textRef.current?.focus();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open]);

  const start = () => {
    setKind("WISH");
    setText("");
    setEmail("");
    setError(null);
    setSent(false);
    setOpen(true);
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!text.trim()) return;
    setBusy(true);
    setError(null);
    try {
      const status = await sendFeedback({
        kind,
        text: text.trim(),
        tool,
        page: page ?? window.location.pathname,
        courseId: courseId || null,
        contactEmail: email.trim() || null,
      });
      if (status === 201) setSent(true);
      else if (status === 429) setError("Sie haben heute schon viele Rückmeldungen geschickt. Bitte versuchen Sie es morgen wieder.");
      else if (status === 400) setError("Bitte prüfen Sie Text und E-Mail-Adresse.");
      else setError("Senden hat nicht geklappt. Bitte versuchen Sie es später noch einmal.");
    } catch {
      setError("Senden hat nicht geklappt. Bitte versuchen Sie es später noch einmal.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <button type="button" className={`fixed bottom-4 right-4 z-40 ${classes.button}`} onClick={start}>
        Feedback
      </button>
      {open && (
        <div className="fixed inset-0 z-50 flex items-end justify-end bg-black/30 p-4 sm:items-center sm:justify-center">
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="feedback-title"
            className={`w-full max-w-md ${classes.panel}`}
          >
            <h2 id="feedback-title" className="mb-3 text-lg font-semibold">
              Wunsch oder Fehler melden
            </h2>
            {sent ? (
              <>
                <p className="mb-4 text-sm">Danke! Ihre Rückmeldung ist angekommen.</p>
                <div className="flex justify-end">
                  <button type="button" className={classes.primary} onClick={() => setOpen(false)}>
                    Schließen
                  </button>
                </div>
              </>
            ) : (
              <form onSubmit={submit} className="space-y-3">
                <fieldset className="flex gap-4 text-sm">
                  <legend className="sr-only">Art</legend>
                  <label className="flex items-center gap-1.5">
                    <input type="radio" name="feedback-kind" checked={kind === "WISH"} onChange={() => setKind("WISH")} />
                    Wunsch
                  </label>
                  <label className="flex items-center gap-1.5">
                    <input type="radio" name="feedback-kind" checked={kind === "BUG"} onChange={() => setKind("BUG")} />
                    Fehler
                  </label>
                </fieldset>
                <label className="block text-sm">
                  <span className="mb-1 block font-medium">
                    {kind === "BUG" ? "Was ist passiert?" : "Was wünschen Sie sich?"}
                  </span>
                  <textarea
                    ref={textRef}
                    required
                    rows={5}
                    maxLength={MAX_TEXT}
                    value={text}
                    onChange={(e) => setText(e.target.value)}
                    className={`w-full ${classes.input}`}
                  />
                </label>
                <label className="block text-sm">
                  <span className="mb-1 block font-medium">E-Mail für eine Antwort (optional)</span>
                  <input
                    type="email"
                    maxLength={254}
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    className={`w-full ${classes.input}`}
                  />
                </label>
                <p className={`text-xs ${classes.muted}`}>
                  Mit Ihrer Nachricht speichern wir Werkzeug, Seite, Kurs, Browser und Zeitpunkt. Nur das
                  HESTIA-Team liest sie. Die E-Mail-Adresse löschen wir, sobald die Meldung bearbeitet ist,
                  die Meldung selbst nach zwei Jahren.
                </p>
                {error && (
                  <p role="alert" className={`text-sm ${classes.error}`}>
                    {error}
                  </p>
                )}
                <div className="flex justify-end gap-2">
                  <button type="button" className={classes.secondary} onClick={() => setOpen(false)}>
                    Abbrechen
                  </button>
                  <button type="submit" className={classes.primary} disabled={busy || !text.trim()}>
                    {busy ? "Wird gesendet …" : "Senden"}
                  </button>
                </div>
              </form>
            )}
          </div>
        </div>
      )}
    </>
  );
}
