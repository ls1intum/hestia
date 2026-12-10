import { useReducer, type ReactNode } from "react";
import { Clock } from "lucide-react";
import { useNavigate } from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import { parseExamPdf } from "@/lib/api/api-parse";
import { validateUploadFile } from "@/lib/parsing/pdf-precheck";
import { formatParseEstimate } from "@/lib/parsing/parse-estimate";
import { useSolverModels } from "@/lib/api/api-models";
import {
  resolveSelectableDefault,
  selectableModels,
} from "@/lib/exam/llm-models";
import { useToast } from "@/hooks/ui/use-toast";
import {
  createExam,
  deleteExam,
  uploadExamPdf,
  uploadSolution,
  createSection,
  createBlock,
  createTask,
} from "@/lib/api/api-client";
import { WizardShell } from "./WizardShell";
import { UploadStep } from "./UploadStep";
import { SolverModelStep } from "./SolverModelStep";
import { MetadataStep } from "./MetadataStep";
import { CoursePickerStep, CREATE_COURSE, NO_COURSE } from "./CoursePickerStep";
import { useCreateCourse } from "@/hooks/data/use-learning-goals";

export type StartExamMode = "pdf" | "manual";

type Step = "upload" | "solver" | "course" | "metadata";

const PDF_STEPS: Step[] = ["upload", "course", "solver"];
const MANUAL_STEPS: Step[] = ["metadata", "course", "solver"];

const SCAFFOLD_CONTEXT =
  "Enter the shared context for the tasks in this section here — instructions, definitions, code snippets, or any reference material the AI should consider when solving.";
const SCAFFOLD_TASK =
  "Example: Explain two levels of Bloom's Taxonomy in short terms and give one exam-question example for each level.";

/**
 * Guided, one-question-per-step exam creation. Driven by `mode`:
 * - "pdf":    Drop PDF (+ optional model solution) → choose course → pick solver →
 *             lands on the parsing loading screen. Nothing is created until the
 *             final confirm: the exam is created, the PDF uploaded, and parsing
 *             fired only when the last step ("Open exam") is confirmed. The
 *             backend owns the parser model choice (no client-side model
 *             selection). One exam per PDF.
 * - "manual": Metadata → choose course → pick solver → creates a scaffolded exam
 *             and drops the author into the editor.
 * Open when `mode` is non-null; `onClose` clears it in the parent.
 */
interface WizardState {
  stepIndex: number;
  busy: boolean;
  file: File | null;
  solutionFile: File | null;
  /** Page count of the uploaded PDF (for the pre-parse estimate); null = unknown. */
  pageCount: number | null;
  solverId: string;
  courseValue: string;
  newCourseName: string;
  title: string;
}

const wizardReducer = (state: WizardState, patch: Partial<WizardState>): WizardState => ({
  ...state,
  ...patch,
});

const initialWizardState = (solverId: string): WizardState => ({
  stepIndex: 0,
  busy: false,
  file: null,
  solutionFile: null,
  pageCount: null,
  solverId,
  courseValue: NO_COURSE,
  newCourseName: "",
  title: "",
});

export const StartExamDialog = ({
  mode,
  onClose,
}: {
  mode: StartExamMode | null;
  onClose: () => void;
}) => {
  const navigate = useNavigate();
  const { toast } = useToast();
  const queryClient = useQueryClient();
  const onError = (msg: string) =>
    toast({ title: msg, variant: "destructive" });

  const createCourse = useCreateCourse();
  const { data: solverCatalog } = useSolverModels();
  const defaultSolverId = resolveSelectableDefault(
    selectableModels(solverCatalog?.models ?? []),
    solverCatalog?.defaultId,
  );

  // Fresh state per open comes from the parent remounting this dialog (keyed by
  // an open counter), which re-runs the initializer — so there is deliberately
  // no reset-on-open effect here.
  const [form, dispatch] = useReducer(wizardReducer, defaultSolverId, initialWizardState);
  const { stepIndex, busy, file, solutionFile, pageCount, solverId, courseValue, newCourseName, title } = form;
  const setStepIndex = (stepIndex: number) => dispatch({ stepIndex });
  const setBusy = (busy: boolean) => dispatch({ busy });
  const setFile = (file: File | null) => dispatch({ file });
  const setSolutionFile = (solutionFile: File | null) => dispatch({ solutionFile });
  const setPageCount = (pageCount: number | null) => dispatch({ pageCount });
  const setSolverId = (solverId: string) => dispatch({ solverId });
  const setCourseValue = (courseValue: string) => dispatch({ courseValue });
  const setNewCourseName = (newCourseName: string) => dispatch({ newCourseName });
  const setTitle = (title: string) => dispatch({ title });

  const activeMode: StartExamMode = mode ?? "pdf";
  const steps = activeMode === "manual" ? MANUAL_STEPS : PDF_STEPS;
  const step = steps[stepIndex];
  const open = mode !== null;

  const goBack = () => setStepIndex(Math.max(0, stepIndex - 1));

  // Resolve the course id to put the exam into. Nothing chosen means null: the
  // server then uses the personal course ("Einzelkram"). When the author chose
  // "create new", the empty course is created now (once) and its id reused.
  // Throws on failure so callers can abort instead of silently using another course.
  const resolveCourseId = async (): Promise<string | null> => {
    if (courseValue === NO_COURSE) return null;
    if (courseValue === CREATE_COURSE) {
      const course = await createCourse.mutateAsync(newCourseName.trim());
      return course.id;
    }
    return courseValue;
  };

  // PDF: create the exam (with the chosen solver), upload the PDF, and fire
  // parsing (the backend picks the parser model). Fired only on the final
  // confirm. Returns the new exam id on success (or null on failure, in which
  // case the exam is rolled back so the author can retry cleanly).
  const startParsing = async (): Promise<string | null> => {
    if (!file) return null;
    setBusy(true);

    let courseId: string | null;
    try {
      courseId = await resolveCourseId();
    } catch (e) {
      console.error("create course failed", e);
      setBusy(false);
      onError("Couldn't create the course. Please try again.");
      return null;
    }

    const baseTitle = file.name.replace(/\.(pdf|docx)$/i, "");

    let examRow;
    try {
      examRow = await createExam({
        title: baseTitle,
        source: "pdf",
        status: "parsing",
        solver_model: solverId,
        course_id: courseId,
      });
    } catch (e) {
      console.error("exam insert failed", e);
      setBusy(false);
      onError("Couldn't start parsing. Please try again.");
      return null;
    }

    let storagePath: string;
    try {
      const res = await uploadExamPdf(examRow.id, file);
      storagePath = res.storage_path;
    } catch (e) {
      console.error("upload failed", e);
      try {
        await deleteExam(examRow.id);
      } catch {
        /* best-effort */
      }
      setBusy(false);
      // Surface the server's specific message (e.g. a .docx conversion failure)
      // when present, falling back to the generic one.
      onError(
        (e as Error)?.message || "Couldn't start parsing. Please try again.",
      );
      return null;
    }

    // Uploaded before the parse starts: the server reads it right after the
    // exam's tasks exist. A failure here must not block the exam itself.
    if (solutionFile) {
      try {
        await uploadSolution(examRow.id, solutionFile);
      } catch (e) {
        console.error("solution upload failed", e);
        onError("The model solution could not be uploaded; you can add it later while grading.");
      }
    }

    parseExamPdf({
      examId: examRow.id,
      storagePath,
    }).catch((e) => console.error("invoke parse-exam-pdf failed", e));

    queryClient.invalidateQueries({ queryKey: ["exams-list"] });
    setBusy(false);
    return examRow.id;
  };

  // PDF: send the author to the parsing loading screen.
  const finishPdf = (id: string) => {
    queryClient.invalidateQueries({ queryKey: ["exams-list"] });
    toast({
      title: "Parsing started — we'll update your dashboard when it's ready.",
    });
    onClose();
    navigate(`/exams/${id}/edit`);
  };

  // Manual: create the exam now (course linked) + scaffold a starter section,
  // then open the editor.
  const finishManual = async () => {
    setBusy(true);
    let courseId: string | null;
    try {
      courseId = await resolveCourseId();
    } catch (e) {
      console.error("create course failed", e);
      setBusy(false);
      onError("Couldn't create the course. Please try again.");
      return;
    }
    let exam;
    try {
      exam = await createExam({
        title: title.trim(),
        source: "manual",
        status: "draft",
        solver_model: solverId,
        course_id: courseId,
      });
    } catch {
      setBusy(false);
      onError("Could not create exam. Please try again.");
      return;
    }

    const examId = exam.id;
    // Sequential inserts (ascending position) so the backend's shift-on-insert
    // can't race them into a scrambled order.
    try {
      const sec = await createSection({
        exam_id: examId,
        position: 0,
        name: "Section 1",
      });
      await createBlock({
        exam_id: examId,
        section_id: sec.id,
        position: 0,
        kind: "context",
        content: SCAFFOLD_CONTEXT,
      });
      await createBlock({
        exam_id: examId,
        section_id: sec.id,
        position: 1,
        kind: "figure",
        content: "",
      });
      await createTask({
        exam_id: examId,
        section_id: sec.id,
        position: 2,
        type: "text",
        prompt: SCAFFOLD_TASK,
      });
    } catch (e) {
      console.error("manual scaffold failed", e);
    }

    onClose();
    navigate(`/exams/${examId}/edit`);
  };

  const handleNext = async () => {
    if (busy) return;
    if (activeMode === "pdf") {
      if (step === "upload") {
        // Completable pre-checks fire here, before any exam is created — so the
        // author gets immediate feedback instead of a server-side parse failure.
        // The same pass yields the page count for the final step's time estimate
        // (null for docx / unreadable PDFs → no estimate).
        if (file) {
          const { error, pageCount } = await validateUploadFile(file);
          if (error) return onError(error);
          setPageCount(pageCount);
        }
        if (solutionFile) {
          const { error } = await validateUploadFile(solutionFile);
          if (error) return onError(`Model solution: ${error}`);
        }
        return setStepIndex(1);
      }
      if (step === "course") {
        // No side effects here anymore — the exam is created and parsing fired
        // only on the final confirm.
        return setStepIndex(2);
      }
      if (step === "solver") {
        const id = await startParsing();
        if (id) finishPdf(id);
        return;
      }
    } else {
      if (step === "metadata") return setStepIndex(1);
      if (step === "course") return setStepIndex(2);
      if (step === "solver") return void finishManual();
    }
  };

  const meta = (): {
    heading: string;
    subtitle?: string;
    nextLabel: string;
    nextVariant?: "primary" | "muted";
    nextNote?: string;
    nextInfo?: ReactNode;
    disabled: boolean;
    body: ReactNode;
  } => {
    switch (step) {
      case "upload":
        return {
          heading: "Import an Exam",
          subtitle: "Upload an exam and we'll extract the tasks automatically.",
          nextLabel: "Continue",
          disabled: !file,
          body: (
            <UploadStep
              file={file}
              onChange={setFile}
              solutionFile={solutionFile}
              onSolutionChange={setSolutionFile}
              onError={onError}
            />
          ),
        };
      case "metadata":
        return {
          heading: "Exam Metadata",
          nextLabel: "Continue",
          disabled: !title.trim(),
          body: (
            <MetadataStep
              title={title}
              onTitleChange={setTitle}
              onSubmit={handleNext}
            />
          ),
        };
      case "solver": {
        // On the PDF flow this is the final confirm that actually starts parsing,
        // so show a rough page-count-based time estimate left of the button.
        const estimate =
          activeMode === "pdf" && pageCount
            ? formatParseEstimate(pageCount)
            : null;
        return {
          heading: "Which LLM should solve the exam?",
          nextLabel: activeMode === "pdf" ? "Start Parsing" : "Create exam",
          nextInfo: estimate ? (
            <span className="inline-flex items-center gap-1">
              <Clock size={12} aria-hidden="true" />
              {`Est. ${estimate}`}
            </span>
          ) : undefined,
          disabled: !solverId,
          body: <SolverModelStep value={solverId} onChange={setSolverId} />,
        };
      }
      case "course": {
        // Nothing picked yet → the step is skippable: the exam goes into the
        // personal course, so the primary button greys out into "Skip" with a note.
        const skipping = courseValue === NO_COURSE;
        return {
          heading: "Choose a course",
          nextLabel: skipping ? "Skip" : "Continue",
          nextVariant: skipping ? "muted" : "primary",
          nextNote: skipping
            ? "The exam goes into Einzelkram; you can move it to a course later"
            : undefined,
          disabled: courseValue === CREATE_COURSE && !newCourseName.trim(),
          body: (
            <CoursePickerStep
              value={courseValue}
              onChange={setCourseValue}
              newCourseName={newCourseName}
              onNewCourseNameChange={setNewCourseName}
            />
          ),
        };
      }
    }
  };

  const m = meta();

  return (
    <WizardShell
      open={open}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      title={m.heading}
      subtitle={m.subtitle}
      stepIndex={stepIndex}
      stepCount={steps.length}
      onBack={stepIndex === 0 ? undefined : goBack}
      onNext={handleNext}
      nextLabel={m.nextLabel}
      nextVariant={m.nextVariant}
      nextNote={m.nextNote}
      nextInfo={m.nextInfo}
      nextDisabled={m.disabled}
      busy={busy}
    >
      {m.body}
    </WizardShell>
  );
};
