import { useEffect, useState } from "react";
import { Loader2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { errorMessage, handleAuthError } from "@/lib/api";

/** What the dialog creates: a new course with its first session, or a session in a course (none: the personal course). */
export type QuickCreateTarget =
  | { kind: "course" }
  | { kind: "session"; courseId?: string; courseTitle?: string; suggestedTitle?: string };

interface Props {
  target: QuickCreateTarget | null;
  onOpenChange: (open: boolean) => void;
  /** Creates what was asked for and opens the session; rejects with the reason if saving failed. */
  onCreate: (names: { courseTitle?: string; sessionTitle: string }) => Promise<void>;
}

/** Asks only for the names, then creates the course and/or session and goes straight into the wizard. */
export function QuickCreateDialog({ target, onOpenChange, onCreate }: Props) {
  const [courseTitle, setCourseTitle] = useState("");
  const [sessionTitle, setSessionTitle] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const isCourse = target?.kind === "course";

  useEffect(() => {
    if (!target) return;
    setError(null);
    setBusy(false);
    setCourseTitle("");
    setSessionTitle(target.kind === "course" ? "Sitzung 1" : target.suggestedTitle ?? "");
  }, [target]);

  const canSubmit = !busy && sessionTitle.trim() !== "" && (!isCourse || courseTitle.trim() !== "");

  const submit = async () => {
    if (!canSubmit) return;
    setBusy(true);
    setError(null);
    try {
      await onCreate({ courseTitle: isCourse ? courseTitle.trim() : undefined, sessionTitle: sessionTitle.trim() });
      onOpenChange(false);
    } catch (e) {
      if (!handleAuthError(e)) setError(errorMessage(e, "Das hat nicht geklappt. Bitte versuch es noch einmal."));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Dialog open={target !== null} onOpenChange={(open) => !busy && onOpenChange(open)}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>{isCourse ? "Neuer Kurs" : "Neue Sitzung"}</DialogTitle>
          <DialogDescription>
            {isCourse
              ? "Gib dem Kurs und seiner ersten Sitzung einen Namen. Kurseinstellungen kannst du später festlegen."
              : target?.kind === "session" && target.courseTitle
                ? `Die Sitzung kommt in den Kurs „${target.courseTitle}“.`
                : "Wie soll die Sitzung heißen?"}
          </DialogDescription>
        </DialogHeader>
        <form
          className="space-y-4 py-2"
          onSubmit={(e) => {
            e.preventDefault();
            void submit();
          }}
        >
          {isCourse && (
            <div className="space-y-1.5">
              <Label htmlFor="quick-course-title">Kursname</Label>
              <Input
                id="quick-course-title"
                placeholder="z. B. Algorithmen und Datenstrukturen"
                value={courseTitle}
                onChange={(e) => setCourseTitle(e.target.value)}
                disabled={busy}
                autoFocus
              />
            </div>
          )}
          <div className="space-y-1.5">
            <Label htmlFor="quick-session-title">{isCourse ? "Erste Sitzung" : "Name der Sitzung"}</Label>
            <Input
              id="quick-session-title"
              placeholder="z. B. Einführung in die Rekursion"
              value={sessionTitle}
              onChange={(e) => setSessionTitle(e.target.value)}
              disabled={busy}
              autoFocus={!isCourse}
            />
          </div>
          {error && <p className="text-sm text-destructive font-body">{error}</p>}
          {/* Lets Enter submit the form */}
          <button type="submit" className="hidden" aria-hidden tabIndex={-1} />
        </form>
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)} disabled={busy}>Abbrechen</Button>
          <Button onClick={() => void submit()} disabled={!canSubmit} className="gap-2">
            {busy && <Loader2 className="h-4 w-4 animate-spin" />}
            Los geht's
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
