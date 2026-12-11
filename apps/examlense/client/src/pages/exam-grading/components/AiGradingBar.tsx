import { useState } from "react";
import { Loader2, Sparkles, Upload } from "lucide-react";
import { useQueryClient } from "@tanstack/react-query";
import { Button } from "@/components/ui/button";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { useToast } from "@/hooks/ui/use-toast";
import { examKey } from "@/hooks/data/use-exam";
import { useSolverModels } from "@/lib/api/api-models";
import { readSolution, startAiGrading, uploadSolution } from "@/lib/api/api-client";
import { quickCheckUpload, UPLOAD_ACCEPT } from "@/lib/parsing/pdf-precheck";
import { resolveSelectableDefault, selectableModels } from "@/lib/exam/llm-models";
import { cn } from "@/lib/utils/utils";
import type { Examination } from "@/lib/exam/exam-helpers";

const SOLUTION_STATUS: Record<string, string> = {
  parsing: "Reading model solution…",
  done: "Model solution read",
  failed: "Model solution could not be read",
};

/**
 * Grading-mode controls for the model solution and the AI judge: upload or
 * replace the solution, (re-)read it into the reference answers, and let a
 * chosen judge model grade the answers against them. Grades arrive live over
 * the exam's SSE stream; a teacher's own grade is never overwritten.
 */
export const AiGradingBar = ({ exam }: { exam: Examination }) => {
  const qc = useQueryClient();
  const { toast } = useToast();
  const { data: catalog } = useSolverModels();
  const judges = selectableModels(catalog?.models ?? []);
  const [judge, setJudge] = useState(() => resolveSelectableDefault(judges, catalog?.defaultId));
  const [busy, setBusy] = useState<"upload" | "read" | "grade" | null>(null);

  const refreshExam = () => qc.invalidateQueries({ queryKey: examKey(exam.id) });
  const fail = (err: unknown, fallback: string) =>
    toast({ title: err instanceof Error && err.message ? err.message : fallback, variant: "destructive" });

  const run = async (kind: "upload" | "read" | "grade", action: () => Promise<void>, fallback: string) => {
    setBusy(kind);
    try {
      await action();
    } catch (err) {
      fail(err, fallback);
    } finally {
      setBusy(null);
      refreshExam();
    }
  };

  const onUpload = (file: File | undefined) => {
    if (!file) return;
    const msg = quickCheckUpload(file);
    if (msg) return toast({ title: msg, variant: "destructive" });
    void run("upload", async () => {
      await uploadSolution(exam.id, file);
      await readSolution(exam.id);
    }, "The model solution could not be uploaded.");
  };

  const onRead = () =>
    run("read", async () => {
      await readSolution(exam.id);
    }, "The model solution could not be read.");

  const onGrade = () =>
    run("grade", async () => {
      const res = await startAiGrading(exam.id, judge || undefined);
      toast({
        title: res.tasks > 0
          ? `AI grading started for ${res.tasks} task${res.tasks === 1 ? "" : "s"}.`
          : "Nothing to grade: no answered task has a reference answer yet.",
      });
    }, "AI grading could not be started.");

  const reading = exam.solution_status === "parsing";
  const grading = exam.ai_grading === true;
  // A new solution during AI grading would change the reference answers the judge compares against.
  const solutionLocked = busy !== null || reading || grading;
  // A read can end `done` with an error: some tasks got no reference answer and a new read may fill them in.
  const partial = exam.solution_status === "done" && !!exam.solution_error;
  const status = !exam.solution_file_url
    ? "No model solution"
    : partial
      ? "Model solution partly read"
      : SOLUTION_STATUS[exam.solution_status ?? ""] ?? "Model solution uploaded";

  return (
    <div className="ml-auto flex flex-wrap items-center gap-hestia-2 text-xs">
      <span className="text-hestia-text-muted">{status}</span>
      <label
        aria-disabled={solutionLocked}
        className={cn(
          "inline-flex items-center gap-1 rounded-hestia-md border border-hestia-border bg-hestia-surface px-hestia-2 py-1 font-medium text-hestia-text",
          solutionLocked ? "cursor-not-allowed opacity-50" : "cursor-pointer hover:border-hestia-primary/60",
        )}
      >
        {busy === "upload" ? <Loader2 size={12} className="animate-spin" /> : <Upload size={12} />}
        {exam.solution_file_url ? "Replace solution" : "Upload solution"}
        <input
          type="file"
          accept={UPLOAD_ACCEPT}
          className="sr-only"
          disabled={solutionLocked}
          onChange={(e) => {
            onUpload(e.target.files?.[0]);
            e.target.value = "";
          }}
        />
      </label>
      {exam.solution_file_url && (exam.solution_status !== "done" || partial) && !reading && (
        <Button size="sm" variant="outline" className="h-7 text-xs" disabled={solutionLocked} onClick={onRead}>
          {busy === "read" && <Loader2 size={12} className="mr-1 animate-spin" />}
          Read solution
        </Button>
      )}
      <Select value={judge} onValueChange={setJudge}>
        <SelectTrigger aria-label="Judge model" className="h-7 w-[190px] text-xs">
          <SelectValue placeholder="Judge model" />
        </SelectTrigger>
        <SelectContent>
          {judges.map((m) => (
            <SelectItem key={m.id} value={m.id} className="text-xs">
              {m.external ? `${m.label} · consent required` : m.label}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
      <Button size="sm" className="h-7 text-xs" disabled={busy !== null || grading || reading || !judge} onClick={onGrade}>
        {busy === "grade" || grading
          ? <Loader2 size={12} className="mr-1 animate-spin" />
          : <Sparkles size={12} className="mr-1" />}
        {grading ? "AI grading…" : "Grade the AI's answers"}
      </Button>
      {exam.solution_file_url && exam.solution_error && !reading && (
        <p
          role="status"
          className={cn("basis-full text-right", partial ? "text-hestia-warning" : "text-hestia-danger")}
        >
          {exam.solution_error}
        </p>
      )}
    </div>
  );
};
