// Identical in the ExamLense, LearningGoalHub and Workshopper clients (there is no shared client
// library); change all three copies together. Only the class names and, optionally, the texts
// (`texts`, German by default) come from the app.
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

/** The button's and dialog's texts; an app with an English UI passes its own. */
export interface FeedbackTexts {
  button: string;
  title: string;
  thanks: string;
  close: string;
  kind: string;
  wish: string;
  bug: string;
  bugQuestion: string;
  wishQuestion: string;
  email: string;
  notice: string;
  cancel: string;
  send: string;
  sending: string;
  tooMany: string;
  invalid: string;
  failed: string;
}

export const FEEDBACK_TEXTS_DE: FeedbackTexts = {
  button: "Feedback",
  title: "Wunsch oder Fehler melden",
  thanks: "Danke! Ihre Rückmeldung ist angekommen.",
  close: "Schließen",
  kind: "Art",
  wish: "Wunsch",
  bug: "Fehler",
  bugQuestion: "Was ist passiert?",
  wishQuestion: "Was wünschen Sie sich?",
  email: "E-Mail für eine Antwort (optional)",
  notice:
    "Mit Ihrer Nachricht speichern wir Werkzeug, Seite, Kurs, Browser und Zeitpunkt. Nur das HESTIA-Team liest sie. " +
    "Die E-Mail-Adresse löschen wir, sobald die Meldung bearbeitet ist, die Meldung selbst nach zwei Jahren.",
  cancel: "Abbrechen",
  send: "Senden",
  sending: "Wird gesendet …",
  tooMany: "Sie haben heute schon viele Rückmeldungen geschickt. Bitte versuchen Sie es morgen wieder.",
  invalid: "Bitte prüfen Sie Text und E-Mail-Adresse.",
  failed: "Senden hat nicht geklappt. Bitte versuchen Sie es später noch einmal.",
};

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
  texts = FEEDBACK_TEXTS_DE,
}: {
  tool: FeedbackTool;
  courseId?: string | null;
  /** Defaults to the browser's path; the query string is never sent. */
  page?: string;
  classes: FeedbackClasses;
  texts?: FeedbackTexts;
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
      else if (status === 429) setError(texts.tooMany);
      else if (status === 400) setError(texts.invalid);
      else setError(texts.failed);
    } catch {
      setError(texts.failed);
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <button type="button" className={`fixed bottom-4 right-4 z-40 ${classes.button}`} onClick={start}>
        {texts.button}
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
              {texts.title}
            </h2>
            {sent ? (
              <>
                <p className="mb-4 text-sm">{texts.thanks}</p>
                <div className="flex justify-end">
                  <button type="button" className={classes.primary} onClick={() => setOpen(false)}>
                    {texts.close}
                  </button>
                </div>
              </>
            ) : (
              <form onSubmit={submit} className="space-y-3">
                <fieldset className="flex gap-4 text-sm">
                  <legend className="sr-only">{texts.kind}</legend>
                  <label className="flex items-center gap-1.5">
                    <input type="radio" name="feedback-kind" checked={kind === "WISH"} onChange={() => setKind("WISH")} />
                    {texts.wish}
                  </label>
                  <label className="flex items-center gap-1.5">
                    <input type="radio" name="feedback-kind" checked={kind === "BUG"} onChange={() => setKind("BUG")} />
                    {texts.bug}
                  </label>
                </fieldset>
                <label className="block text-sm">
                  <span className="mb-1 block font-medium">
                    {kind === "BUG" ? texts.bugQuestion : texts.wishQuestion}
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
                  <span className="mb-1 block font-medium">{texts.email}</span>
                  <input
                    type="email"
                    maxLength={254}
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    className={`w-full ${classes.input}`}
                  />
                </label>
                <p className={`text-xs ${classes.muted}`}>
                  {texts.notice}
                </p>
                {error && (
                  <p role="alert" className={`text-sm ${classes.error}`}>
                    {error}
                  </p>
                )}
                <div className="flex justify-end gap-2">
                  <button type="button" className={classes.secondary} onClick={() => setOpen(false)}>
                    {texts.cancel}
                  </button>
                  <button type="submit" className={classes.primary} disabled={busy || !text.trim()}>
                    {busy ? texts.sending : texts.send}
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
