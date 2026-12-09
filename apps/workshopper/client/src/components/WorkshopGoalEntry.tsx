import { useState, useCallback, useRef, useEffect } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from "@/components/ui/card";
import { Textarea } from "@/components/ui/textarea";
import { LearningGoalPlan, KeptGoal, GoalSuggestion, CourseGoal } from "@/lib/workshop-generator";
import { ApiError, refineGoal, fixGoalsGrammar, handleAuthError, confirmReview, errorMessage } from "@/lib/api";
import type { LeaveGuard } from "@/hooks/useWizardState";
import {
  AlertDialog, AlertDialogCancel, AlertDialogContent, AlertDialogDescription,
  AlertDialogFooter, AlertDialogHeader, AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { toast } from "@/hooks/use-toast";
import {
  ArrowLeft, Plus, Trash2, Check, X, Loader2,
  Sparkles, ArrowRight, AlertCircle, RotateCcw,
} from "lucide-react";
import { CoreGoalPicker } from "./CoreGoalPicker";
import { GoalBulkImport } from "./GoalBulkImport";
import { fixGrammarOfOwnGoals, isCoreGoalId } from "@/lib/core-goals";
import { createLimiter } from "@/lib/task-queue";

// ── Types ─────────────────────────────────────────────────────────────
interface GoalDraft {
  id: string;
  text: string;
  suggestions: GoalSuggestion[];
  checking: boolean;
  dirty: boolean;
  looksGood?: boolean;
  /** Waiting for a free slot of the AI check queue */
  queued?: boolean;
  /** Why the last AI check failed (shown at the goal with a retry button) */
  checkError?: string;
  /** The text the AI last checked, or a suggestion accepted from it; needs no grammar fix */
  checkedText?: string;
  bloomLevel?: string;
  soloLevel?: string;
  session?: string;
  subSkills?: { id: string; text: string; bloomLevel?: string; soloLevel?: string }[];
  /** The goal changed or was removed since the session was linked to it or last confirmed */
  review?: string;
  reviewLinkId?: string;
  reviewGoalVersion?: number;
}

/** The server's limits (UsageGuard): goals per session and characters per goal */
const MAX_GOALS = 20;
const MAX_GOAL_LENGTH = 1000;
/** Shorter goals are not worth an AI check */
const MIN_CHECK_LENGTH = 15;
/** AI checks running at once; more at a time only gets them rate-limited by the gateway */
const CHECK_CONCURRENCY = 2;
/** The grammar fix on Continue is optional polish: after this long, continue with the goals as entered */
const GRAMMAR_FIX_TIMEOUT_MS = 20_000;

const sleep = (ms: number) => new Promise(resolve => setTimeout(resolve, ms));

/** Busy (429), server or network errors are worth one more try after a pause; others are not. */
const isTransient = (e: unknown) =>
  e instanceof TypeError || (e instanceof ApiError && (e.status === 429 || e.status >= 500));

/** A short German reason for a failed check. */
function checkErrorText(e: unknown): string {
  if (e instanceof ApiError) {
    if (e.status === 429) return "Die KI ist gerade ausgelastet.";
    if (e.status === 400) return errorMessage(e, "Das Lernziel konnte nicht geprüft werden.");
    if (e.status >= 500) return "Die KI hat nicht rechtzeitig geantwortet.";
  }
  if (e instanceof TypeError) return "Keine Verbindung zum Server.";
  return "Das Lernziel konnte nicht geprüft werden.";
}

interface Props {
  initialInput: {
    duration?: number;
    participants?: number;
    sessionType?: string;
    studentBackground?: string;
  };
  /** The course of the session (goals live there); null until the session is saved. */
  courseId?: string | null;
  onBack: () => void;
  onContinue: (goals: LearningGoalPlan[]) => void;
  isLoading?: boolean;
  initialGoals?: LearningGoalPlan[];
  /** Goal edits kept as a draft earlier; shown instead of initialGoals until applied or discarded. */
  keptGoals?: KeptGoal[] | null;
  /** Keeps the current goals as a draft (or clears the draft with null) without regenerating. */
  onKeepDraft?: (goals: KeptGoal[] | null) => void;
  /** Lets the wizard ask before navigating away while goal changes are not applied. */
  registerLeaveGuard?: (guard: LeaveGuard | null) => void;
}

const toDraft = (g: KeptGoal): GoalDraft => ({ ...g, suggestions: [], checking: false, dirty: false });
const toKept = (g: GoalDraft): KeptGoal => ({
  id: g.id, text: g.text, bloomLevel: g.bloomLevel, soloLevel: g.soloLevel, session: g.session, subSkills: g.subSkills,
});
/** What counts as a change: the non-empty goals, in order. */
const goalsKey = (goals: { id: string; text: string }[]) =>
  JSON.stringify(goals.filter(g => g.text.trim()).map(g => [g.id, g.text.trim()]));


// ── Main component ────────────────────────────────────────────────────
export default function WorkshopGoalEntry({ initialInput, courseId = null, onBack, onContinue, isLoading, initialGoals, keptGoals, onKeepDraft, registerLeaveGuard }: Props) {
  const goalsFromSession = (): GoalDraft[] => {
    if (initialGoals && initialGoals.length > 0) {
      return initialGoals.map((g) => ({
        id: g.id ?? `g${Math.random()}`,
        text: g.goal,
        suggestions: [],
        checking: false,
        dirty: false,
        bloomLevel: g.bloomLevel,
        soloLevel: g.soloLevel,
        session: g.session,
        subSkills: g.subSkills,
        review: g.review,
        reviewLinkId: g.reviewLinkId,
        reviewGoalVersion: g.reviewGoalVersion,
      }));
    }
    return [{ id: "g0", text: "", suggestions: [], checking: false, dirty: false }];
  };
  const [goals, setGoals] = useState<GoalDraft[]>(() =>
    keptGoals && keptGoals.length > 0 ? keptGoals.map(toDraft) : goalsFromSession());
  const submittingRef = useRef(false);

  // ── Changes not applied yet ───────────────────────────────────────────
  // Goals are applied by Continue (which regenerates the timetable). Leaving the step with other
  // goals than the last applied or kept ones asks first: keep them as a draft, discard, or stay.
  const [showingKeptDraft, setShowingKeptDraft] = useState(!!(keptGoals && keptGoals.length > 0));
  const goalsRef = useRef(goals);
  goalsRef.current = goals;
  const baselineRef = useRef(goalsKey(goals));
  const [leaveDialog, setLeaveDialog] = useState<{ proceed: () => void } | null>(null);

  const hasUnappliedChanges = () => goalsKey(goalsRef.current) !== baselineRef.current;

  const confirmLeave = (proceed: () => void) => {
    if (hasUnappliedChanges()) setLeaveDialog({ proceed });
    else proceed();
  };

  useEffect(() => {
    registerLeaveGuard?.({ isDirty: hasUnappliedChanges, confirmLeave });
    return () => registerLeaveGuard?.(null);
  });

  /** Throws the kept draft away and shows the goals the timetable was generated from again. */
  const discardKeptDraft = () => {
    const fromSession = goalsFromSession();
    setGoals(fromSession);
    baselineRef.current = goalsKey(fromSession);
    setShowingKeptDraft(false);
    onKeepDraft?.(null);
  };

  const updateGoal = useCallback(
    (id: string, patch: Partial<GoalDraft>) =>
      setGoals((prev) => prev.map((g) => (g.id === id ? { ...g, ...patch } : g))),
    []
  );

  // ── AI checks ────────────────────────────────────────────────────────
  // Checks run through a queue (CHECK_CONCURRENCY at a time), so pasting many goals doesn't fire all
  // requests at once. A goal already waiting or being checked is not queued twice, and a result for a
  // text that changed meanwhile is dropped.
  const checkQueue = useRef(createLimiter(CHECK_CONCURRENCY));
  /** Goals to check once they are in state (added in the same update, e.g. by the bulk import) */
  const pendingChecks = useRef<string[]>([]);

  const checkContext = useCallback((subSkills: GoalDraft["subSkills"]) => ({
    sessionType: initialInput.sessionType,
    duration: initialInput.duration,
    participants: initialInput.participants,
    studentBackground: initialInput.studentBackground,
    subSkills: subSkills?.map(s => s.text) || [],
  }), [initialInput]);

  const runCheck = useCallback(async (id: string) => {
    const draft = goalsRef.current.find(g => g.id === id);
    const text = draft?.text.trim() ?? "";
    if (!draft || text.length < MIN_CHECK_LENGTH) {
      updateGoal(id, { queued: false });
      return;
    }
    updateGoal(id, { queued: false, checking: true, dirty: false, checkError: undefined, suggestions: [], looksGood: false });
    let data: GoalSuggestion[] | undefined;
    let error: unknown;
    for (let attempt = 0; attempt < 2; attempt++) {
      try {
        data = await refineGoal(text, checkContext(draft.subSkills));
        error = undefined;
        break;
      } catch (e) {
        error = e;
        if (!isTransient(e) || attempt === 1) break;
        await sleep(e instanceof ApiError && e.status === 429 ? 5000 : 2000);
      }
    }
    const current = goalsRef.current.find(g => g.id === id);
    if (!current || current.text.trim() !== text) {
      // Edited while the check ran: the result is about an old text
      updateGoal(id, { checking: false });
      return;
    }
    if (error !== undefined) {
      if (handleAuthError(error)) { updateGoal(id, { checking: false }); return; }
      updateGoal(id, { checking: false, checkError: checkErrorText(error) });
      return;
    }
    const suggestions = data ?? [];
    updateGoal(id, { checking: false, suggestions, looksGood: suggestions.length === 0, checkedText: text });
  }, [checkContext, updateGoal]);

  /** Queues the AI check of a goal; `silent` skips the hint for too short goals (bulk checks). */
  const queueCheck = useCallback((id: string, silent = false) => {
    const g = goalsRef.current.find(x => x.id === id);
    if (!g || g.checking || g.queued) return;
    if (g.text.trim().length < MIN_CHECK_LENGTH) {
      if (!silent) toast({ title: "Lernziel zu kurz", description: "Schreib etwas mehr, bevor du es prüfen lässt." });
      return;
    }
    updateGoal(id, { queued: true, checkError: undefined });
    void checkQueue.current(() => runCheck(id));
  }, [runCheck, updateGoal]);

  useEffect(() => {
    if (pendingChecks.current.length === 0) return;
    const ids = pendingChecks.current;
    pendingChecks.current = [];
    ids.forEach(id => queueCheck(id, true));
  }, [goals, queueCheck]);

  /** Goals whose current text the AI has not checked yet */
  const uncheckedIds = goals
    .filter(g => g.text.trim().length >= MIN_CHECK_LENGTH && g.checkedText !== g.text.trim() && !g.checking && !g.queued)
    .map(g => g.id);
  const checksRunning = goals.filter(g => g.checking || g.queued).length;

  const checkAll = () => uncheckedIds.forEach(id => queueCheck(id, true));

  const handleTextChange = (id: string, value: string) => {
    updateGoal(id, { text: value, dirty: true, suggestions: [], looksGood: false, checkError: undefined });
  };

  const acceptSuggestion = (goalId: string, suggestion: GoalSuggestion) => {
    if (suggestion.type === "refine") {
      updateGoal(goalId, { text: suggestion.values[0], suggestions: [], dirty: false, checkedText: suggestion.values[0].trim() });
    } else {
      setGoals((prev) => {
        const idx = prev.findIndex((g) => g.id === goalId);
        if (idx === -1) return prev;
        const newGoals = [...prev];
        const baseGoal = { ...newGoals[idx] };

        newGoals[idx] = { ...baseGoal, text: suggestion.values[0], suggestions: [], dirty: false, checkedText: suggestion.values[0].trim() };

        const extraGoals = suggestion.values.slice(1).map((val, i) => ({
          ...baseGoal, // Preserve bloomLevel, soloLevel, session, subSkills
          id: `g${Date.now()}-${i}`,
          text: val,
          suggestions: [],
          checking: false,
          queued: false,
          checkError: undefined,
          dirty: false,
          checkedText: val.trim(),
        }));
        newGoals.splice(idx + 1, 0, ...extraGoals);
        return newGoals;
      });
    }
  };

  const dismissSuggestion = (goalId: string, idx: number) =>
    setGoals((prev) =>
      prev.map((g) =>
        g.id === goalId ? { ...g, suggestions: g.suggestions.filter((_, i) => i !== idx) } : g
      )
    );

  const addGoal = () => {
    if (goals.length >= MAX_GOALS) {
      toast({ title: "Zu viele Lernziele", description: `Eine Sitzung kann höchstens ${MAX_GOALS} Lernziele haben.` });
      return;
    }
    const newId = `g${Date.now()}`;
    setGoals((prev) => [
      ...prev,
      { id: newId, text: "", suggestions: [], checking: false, dirty: false },
    ]);
    setTimeout(() => {
      document.getElementById(`textarea-${newId}`)?.focus();
    }, 50);
  };

  const removeGoal = (id: string) => setGoals((prev) => prev.filter((g) => g.id !== id));

  const filledCount = goals.filter((g) => g.text.trim().length > 0).length;

  /** Adds pasted goals (empty fields are replaced); with `check`, queues their AI checks. */
  const handleBulkAdd = (texts: string[], check: boolean) => {
    const existing = new Set(goals.map(g => g.text.trim().toLowerCase()));
    const fresh = texts.map(t => t.slice(0, MAX_GOAL_LENGTH)).filter(t => !existing.has(t.toLowerCase()));
    const room = MAX_GOALS - filledCount;
    const added = fresh.slice(0, Math.max(0, room));
    if (added.length === 0) {
      toast({ title: "Keine neuen Lernziele", description: fresh.length === 0 ? "Alle Lernziele stehen schon in der Liste." : `Eine Sitzung kann höchstens ${MAX_GOALS} Lernziele haben.` });
      return;
    }
    const stamp = Date.now();
    const drafts: GoalDraft[] = added.map((text, i) => ({
      id: `g${stamp}-b${i}`, text, suggestions: [], checking: false, dirty: false,
    }));
    setGoals(prev => [...prev.filter(g => g.text.trim().length > 0), ...drafts]);
    if (check) pendingChecks.current.push(...drafts.map(d => d.id));
    if (added.length < texts.length) {
      const skipped = texts.length - added.length;
      toast({ title: `${added.length} Lernziele hinzugefügt`, description: `${skipped} übersprungen (doppelt oder über dem Limit von ${MAX_GOALS}).` });
    }
  };

  /** Adds goals picked from the course (by core id); their text and levels come from core. */
  const handleAddCourseGoals = useCallback((picked: CourseGoal[]) => {
    const newDrafts: GoalDraft[] = picked.map((goal) => ({
      id: goal.id,
      text: goal.text,
      bloomLevel: goal.bloomLevel,
      soloLevel: goal.soloLevel,
      suggestions: [],
      checking: false,
      dirty: false,
    }));

    setGoals((prev) => {
      const nonEmpty = prev.filter((g) => g.text.trim().length > 0);
      const merged = [...nonEmpty, ...newDrafts];
      return merged.length > 0 ? merged : [{ id: "g0", text: "", suggestions: [], checking: false, dirty: false }];
    });
  }, []);

  const [isFixingGrammar, setIsFixingGrammar] = useState(false);

  const handleContinue = async () => {
    // B-2: prevent re-entry between click and first isFixingGrammar re-render
    if (submittingRef.current) return;
    const validGoals = goals.filter((g) => g.text.trim().length > 0);
    if (validGoals.length === 0) return;
    // Splitting goals or picking goals from the course can go past the limit
    if (validGoals.length > MAX_GOALS) {
      toast({ title: "Zu viele Lernziele", description: `Eine Sitzung kann höchstens ${MAX_GOALS} Lernziele haben; bitte entferne ${validGoals.length - MAX_GOALS}.`, variant: "destructive" });
      return;
    }

    submittingRef.current = true;
    setIsFixingGrammar(true);
    const finalGoalsText = validGoals.map((g) => g.text.trim());
    try {
      // Goals the AI already checked (or whose suggestion was accepted) need no grammar fix
      const toFix = validGoals
        .map((g, i) => ({ id: g.id, text: finalGoalsText[i], index: i }))
        .filter((g) => validGoals[g.index].checkedText !== g.text);
      const timeout = new Promise<string[]>((resolve) =>
        setTimeout(() => resolve(toFix.map((g) => g.text)), GRAMMAR_FIX_TIMEOUT_MS));
      const fixed = await Promise.race([fixGrammarOfOwnGoals(toFix, fixGoalsGrammar), timeout]);
      toFix.forEach((g, k) => { finalGoalsText[g.index] = fixed[k] ?? g.text; });
    } catch (e) {
      console.error("Grammar check failed", e);
    } finally {
      setIsFixingGrammar(false);
      submittingRef.current = false;
    }

    const plans: LearningGoalPlan[] = finalGoalsText.map((text, i) => {
      const existingDraft = validGoals[i];
      return {
        id: existingDraft?.id || `g${i}`,
        goal: text,
        originalGoal: text,
        prerequisites: [],
        achieveActivities: [],
        assessActivities: [],
        bloomLevel: existingDraft.bloomLevel,
        soloLevel: existingDraft.soloLevel,
        session: existingDraft.session,
        subSkills: existingDraft.subSkills
      };
    });
    onContinue(plans);
  };

  const canContinue = goals.some((g) => g.text.trim().length > 5) && !isLoading;

  const coreDrafts = goals.filter((g) => isCoreGoalId(g.id));
  const newDrafts = goals.filter((g) => !isCoreGoalId(g.id));

  const confirmGoalReview = async (g: GoalDraft) => {
    if (!courseId || !g.reviewLinkId || g.reviewGoalVersion === undefined) return;
    try {
      await confirmReview(courseId, g.reviewLinkId, g.reviewGoalVersion);
      updateGoal(g.id, { review: undefined, reviewLinkId: undefined, reviewGoalVersion: undefined });
    } catch (err) {
      if (err instanceof ApiError && err.status === 409) {
        toast({ title: "Das Lernziel hat sich wieder geändert", description: "Öffne die Sitzung neu, um den aktuellen Wortlaut zu sehen, und prüf es dann erneut." });
        return;
      }
      toast({ title: "Bestätigen fehlgeschlagen", description: errorMessage(err, "Bitte versuch es noch einmal."), variant: "destructive" });
    }
  };

  const renderGoal = (g: GoalDraft) => (
    <div key={g.id} className="space-y-2 border-b border-border/40 pb-4 mb-4 last:border-0 last:pb-0 last:mb-0">
      {g.review && g.reviewLinkId && (
        <div className="flex items-center gap-2 rounded-md border border-amber-500/40 bg-amber-500/10 px-3 py-1.5 text-xs font-body">
          <AlertCircle className="h-3.5 w-3.5 shrink-0 text-amber-600" />
          <span className="flex-1 text-amber-800 dark:text-amber-300">
            <span className="font-semibold">Prüfen</span> – {g.review === "GOAL_REMOVED" ? "dieses Lernziel wurde entfernt" : "dieses Lernziel wurde geändert, nachdem die Sitzung geplant wurde"}
          </span>
          <Button type="button" variant="outline" size="sm" className="h-6 px-2 text-xs" onClick={() => confirmGoalReview(g)}>
            Geprüft
          </Button>
        </div>
      )}
      {/* Header row */}
      <div className="flex gap-2 items-start">
        <div className="flex-1 relative">
          <Textarea
            id={`textarea-${g.id}`}
            placeholder="z.B. logistische Regression auf Klassifikationsprobleme anwenden…"
            value={g.text}
            onChange={(e) => handleTextChange(g.id, e.target.value)}
            maxLength={MAX_GOAL_LENGTH}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                addGoal();
              }
            }}
            rows={2}
            className="resize-none h-[60px] min-h-[60px] font-body text-sm leading-relaxed"
            disabled={isLoading}
          />
          {(g.checking || g.queued) && (
            <div className="absolute bottom-2 right-2 flex items-center gap-1 text-xs text-muted-foreground bg-background/80 rounded px-1">
              <Loader2 className={`h-3 w-3 ${g.checking ? "animate-spin" : ""}`} /> {g.checking ? "prüft…" : "wartet…"}
            </div>
          )}
        </div>
        <div className="flex flex-col items-stretch gap-1 shrink-0 pt-1">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => queueCheck(g.id)}
            className="h-7 px-2.5 text-xs text-primary hover:text-primary hover:bg-primary/10 border-primary/20 gap-1.5"
            disabled={g.checking || g.queued || isLoading}
            title="Mit KI prüfen"
          >
            <Sparkles className="h-3 w-3" />
            Mit KI prüfen
          </Button>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={() => removeGoal(g.id)}
            className="h-7 px-2.5 text-xs text-destructive gap-1.5 hover:bg-destructive/10 hover:text-destructive"
            disabled={isLoading}
          >
            <Trash2 className="h-3 w-3" />
            Entfernen
          </Button>
        </div>
      </div>
      {/* Failed check: one line at the goal, with a retry */}
      {g.checkError && !g.checking && !g.queued && (
        <div className="rounded-lg border border-destructive/30 bg-destructive/5 px-3 py-2 text-xs flex items-center gap-2">
          <AlertCircle className="h-3.5 w-3.5 text-destructive shrink-0" />
          <p className="flex-1 text-destructive font-body">Prüfung fehlgeschlagen: {g.checkError}</p>
          <Button type="button" size="sm" variant="outline" className="h-6 px-2 text-xs gap-1" onClick={() => queueCheck(g.id)} disabled={isLoading}>
            <RotateCcw className="h-3 w-3" /> Erneut prüfen
          </Button>
        </div>
      )}
      {/* AI suggestions */}
      {g.looksGood && g.suggestions.length === 0 && !g.checking && (
        <div className="rounded-lg border border-emerald-400/30 bg-emerald-500/5 px-3 py-2.5 text-sm flex items-center gap-2">
          <Check className="h-3.5 w-3.5 text-emerald-500 shrink-0" />
          <p className="text-xs text-emerald-700 dark:text-emerald-400 leading-relaxed">
            Passt! Die KI hat an diesem Lernziel nichts gefunden.
          </p>
        </div>
      )}
      {g.suggestions.map((s, sIdx) => (
        <div
          key={sIdx}
          className={`rounded-lg border px-3 py-2.5 text-sm space-y-1.5 ${s.type === "split"
            ? "border-blue-400/30 bg-blue-500/5"
            : "border-amber-400/30 bg-amber-500/5"
            }`}
        >
          {/* G-5: text label so type is readable in grayscale */}
          <div className="flex items-center gap-1.5 mb-0.5">
            <span className={`text-xs font-bold uppercase tracking-wide px-1.5 py-0.5 rounded ${s.type === "split"
                ? "bg-blue-100 text-blue-700 dark:bg-blue-900/30 dark:text-blue-300"
                : "bg-amber-100 text-amber-700 dark:bg-amber-900/30 dark:text-amber-300"
              }`}>
              {s.type === "split" ? "Aufteilen" : "Präzisieren"}
            </span>
          </div>
          <div className="flex items-start gap-1.5">
            <AlertCircle
              className={`h-3.5 w-3.5 mt-0.5 shrink-0 ${s.type === "split" ? "text-blue-500" : "text-amber-500"
                }`}
            />
            <p className="text-xs text-muted-foreground leading-relaxed">{s.message}</p>
          </div>
          {s.values.map((v, vi) => (
            <p key={vi} className="text-xs font-medium text-foreground ml-5 italic">
              {s.type === "split" ? `Ziel ${vi + 1}: ` : "→ "}
              {v}
            </p>
          ))}
          <div className="flex gap-2 ml-5 mt-1">
            <Button
              size="sm"
              variant="outline"
              className="h-6 text-xs gap-1 border-green-500/30 text-green-700 hover:bg-green-500/10"
              onClick={() => acceptSuggestion(g.id, s)}
            >
              <Check className="h-3 w-3" /> Übernehmen
            </Button>
            <Button
              size="sm"
              variant="ghost"
              className="h-6 text-xs gap-1 text-muted-foreground"
              onClick={() => dismissSuggestion(g.id, sIdx)}
            >
              <X className="h-3 w-3" /> Verwerfen
            </Button>
          </div>
        </div>
      ))}
    </div>
  );

  return (
    <div className="space-y-4 pb-20">
      <Card className="border-border/60 shadow-lg relative overflow-visible flex flex-col">
        <CardHeader className="py-4">
          <CardTitle className="font-display text-3xl flex items-center gap-2">
            <Sparkles className="h-5 w-5 text-primary" />
            Lernziele eingeben
          </CardTitle>
          <CardDescription className="font-body text-sm">
            Was sollen die Teilnehmenden nach dieser Sitzung können?
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-5">
          {showingKeptDraft && (
            <div className="p-3 rounded-lg border border-primary/30 bg-primary/5 text-sm font-body flex gap-3 items-start">
              <AlertCircle className="h-4 w-4 shrink-0 mt-0.5 text-primary" />
              <div className="flex-1">
                Diese Lernziele enthalten Änderungen, die du als Entwurf behalten hast. Sie sind noch nicht
                übernommen: „Weiter“ übernimmt sie und erstellt einen neuen Ablaufplan.
              </div>
              <Button variant="outline" size="sm" className="shrink-0" onClick={discardKeptDraft}>
                Entwurf verwerfen
              </Button>
            </div>
          )}

          <div>
            <h3 className="font-display font-semibold text-foreground text-lg mb-4">Option A: Aus den Lernzielen des Kurses wählen</h3>
            <CoreGoalPicker
              courseId={courseId}
              takenIds={coreDrafts.map(g => g.id)}
              onAdd={handleAddCourseGoals}
              disabled={isLoading}
            />

            {coreDrafts.length > 0 && (
              <div className="mt-4 space-y-4">
                {coreDrafts.map(renderGoal)}
              </div>
            )}
          </div>

          <div className="pt-4 border-t border-border/40">
            <div className="flex flex-wrap items-center justify-between gap-2 mb-4">
              <h3 className="font-display font-semibold text-foreground text-lg">Option B: Selbst eingeben</h3>
              {(uncheckedIds.length > 1 || checksRunning > 0) && (
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  onClick={checkAll}
                  disabled={isLoading || uncheckedIds.length === 0}
                  className="h-7 gap-1.5 text-xs text-primary border-primary/20"
                >
                  {checksRunning > 0
                    ? <><Loader2 className="h-3 w-3 animate-spin" /> {checksRunning} in Prüfung</>
                    : <><Sparkles className="h-3 w-3" /> Alle prüfen ({uncheckedIds.length})</>}
                </Button>
              )}
            </div>
            <h4 className="font-body text-md font-medium text-foreground mb-3">
              Die Teilnehmenden können…
            </h4>
            <div className="space-y-4">
              {newDrafts.map(renderGoal)}
            </div>
          </div>

          <div className="space-y-2">
            <Button
              type="button"
              variant="outline"
              onClick={addGoal}
              className="gap-2 w-full border-dashed"
              disabled={isLoading || goals.length >= MAX_GOALS}
            >
              <Plus className="h-4 w-4" /> Weiteres Lernziel hinzufügen
            </Button>
            <GoalBulkImport onAdd={handleBulkAdd} remaining={MAX_GOALS - filledCount} disabled={isLoading} />
          </div>

          {filledCount > 5 && (
            <div className="mt-4 p-3 rounded-lg border border-yellow-500/30 bg-yellow-500/10 text-yellow-700 text-sm font-medium flex gap-3 items-center">
              <Sparkles className="h-4 w-4 shrink-0 text-yellow-600" />
              <div>
                Du hast {filledCount} Lernziele. Wir empfehlen höchstens 5 pro Sitzung, damit sie fokussiert bleibt.
              </div>
            </div>
          )}

        </CardContent>

        {/* Floating Footer Bar */}
        <div className="sticky bottom-4 z-30 mx-4 mb-4 rounded-xl border border-border/80 bg-surface backdrop-blur-md shadow-2xl p-3 flex items-center justify-between gap-4 transition-all">
          <Button
            variant="outline"
            size="sm"
            onClick={() => confirmLeave(onBack)}
            className="gap-2 font-body shrink-0 bg-transparent border-[1.5px] border-primary text-primary hover:bg-primary/5 transition-all duration-150"
          >
            <ArrowLeft className="h-4 w-4" /> Zurück
          </Button>
          <Button onClick={handleContinue} disabled={!canContinue || isFixingGrammar} size="sm" className="px-6 gap-2 shadow-md hover:shadow-lg bg-primary text-primary-foreground font-semibold shrink-0 rounded-lg transition-all duration-150">
            {isFixingGrammar ? (
              <><Loader2 className="h-3.5 w-3.5 animate-spin" /> Wird übernommen…</>
            ) : (
              <>Weiter <ArrowRight className="h-3.5 w-3.5" /></>
            )}
          </Button>
        </div>
      </Card>
      <AlertDialog open={leaveDialog !== null} onOpenChange={(open) => { if (!open) setLeaveDialog(null); }}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>Deine Änderungen an den Lernzielen sind nicht übernommen</AlertDialogTitle>
            <AlertDialogDescription>
              „Weiter“ übernimmt sie und erstellt einen neuen Ablaufplan. Du kannst sie als Entwurf für später
              behalten (der aktuelle Ablaufplan bleibt, wie er ist) oder verwerfen.
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel onClick={() => setLeaveDialog(null)}>Bleiben</AlertDialogCancel>
            <Button
              variant="outline"
              className="text-destructive hover:text-destructive"
              onClick={() => {
                const proceed = leaveDialog?.proceed;
                setLeaveDialog(null);
                proceed?.();
              }}
            >
              Änderungen verwerfen
            </Button>
            <Button
              onClick={() => {
                const proceed = leaveDialog?.proceed;
                const kept = goalsRef.current.filter(g => g.text.trim()).map(toKept);
                onKeepDraft?.(kept.length > 0 ? kept : null);
                baselineRef.current = goalsKey(goalsRef.current);
                setLeaveDialog(null);
                proceed?.();
              }}
            >
              Als Entwurf behalten
            </Button>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  );
}
