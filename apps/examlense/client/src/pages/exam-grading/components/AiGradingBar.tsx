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
  const status = exam.solution_file_url
    ? SOLUTION_STATUS[exam.solution_status ?? ""] ?? "Model solution uploaded"
    : "No model solution";

  return (
    <div className="ml-auto flex flex-wrap items-center gap-hestia-2 text-xs">
      <span className="text-hestia-text-muted" title={exam.solution_error ?? undefined}>
        {status}
      </span>
      <label className="inline-flex cursor-pointer items-center gap-1 rounded-hestia-md border border-hestia-border bg-hestia-surface px-hestia-2 py-1 font-medium text-hestia-text hover:border-hestia-primary/60">
        {busy === "upload" ? <Loader2 size={12} className="animate-spin" /> : <Upload size={12} />}
        {exam.solution_file_url ? "Replace solution" : "Upload solution"}
        <input
          type="file"
          accept={UPLOAD_ACCEPT}
          className="sr-only"
          disabled={busy !== null || reading}
          onChange={(e) => {
            onUpload(e.target.files?.[0]);
            e.target.value = "";
          }}
        />
      </label>
      {exam.solution_file_url && exam.solution_status !== "done" && !reading && (
        <Button size="sm" variant="outline" className="h-7 text-xs" disabled={busy !== null} onClick={onRead}>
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
        {grading ? "AI grading…" : "Grade with AI"}
      </Button>
    </div>
  );
};
