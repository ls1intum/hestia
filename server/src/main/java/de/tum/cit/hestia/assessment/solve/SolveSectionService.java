package de.tum.cit.hestia.assessment.solve;

import de.tum.cit.hestia.assessment.ai.StrategyModels;
import de.tum.cit.hestia.assessment.ai.SolverStrategies;
import de.tum.cit.hestia.assessment.ai.SolverStrategy;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.error.ApiException;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.section.Section;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.section.SectionRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.assessment.prompts.Prompts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Port of supabase/functions/solve-section/index.ts. Solves every task in
 * one section with a single AI call (with one retry for missing answers).
 *
 * Honors the per-section solve lock (`sections.solve_started_at`) so two
 * concurrent invocations cannot race on the same section.
 */
@Service
public class SolveSectionService {

    private static final Logger log = LoggerFactory.getLogger(SolveSectionService.class);
    private static final java.util.regex.Pattern UUID_SHAPE =
        java.util.regex.Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final java.util.regex.Pattern LABEL_SHAPE = java.util.regex.Pattern.compile("^\\[?t\\d+\\]?$");

    /** How many returned task ids look like an id, a task label or something else, e.g. "uuid=0 label=35 other=0". */
    static String idShapes(List<Map<String, Object>> answers) {
        int uuid = 0, label = 0, other = 0;
        for (Map<String, Object> a : answers) {
            String id = a.get("task_id") instanceof String s ? s.trim() : "";
            if (UUID_SHAPE.matcher(id).matches()) uuid++;
            else if (LABEL_SHAPE.matcher(id).matches()) label++;
            else other++;
        }
        return "uuid=" + uuid + " label=" + label + " other=" + other;
    }

    /**
     * A solve makes up to four provider calls (2 attempts × first pass +
     * missing-answer pass), each of which can run for minutes on large
     * sections — the TTL must comfortably exceed that worst case, or the
     * exam-level sweep steals the lock from a slow-but-alive solve and two
     * runs race on the same section. Locks are released in a finally block,
     * so the TTL only matters after a hard crash.
     */
    private static final long SOLVE_LOCK_TTL_SECONDS = 15 * 60;

    private final SectionRepository sectionRepository;
    private final TaskBlockRepository taskRepository;
    private final Access access;
    private final ExaminationRepository examRepository;
    private final SolveCore core;

    public SolveSectionService(
        SectionRepository sectionRepository,
        TaskBlockRepository taskRepository,
        Access access,
        ExaminationRepository examRepository,
        SolveCore core
    ) {
        this.examRepository = examRepository;
        this.sectionRepository = sectionRepository;
        this.taskRepository = taskRepository;
        this.access = access;
        this.core = core;
    }

    public record Result(String status, int requested, int answered) {}

    /** Solve one section for the logged-in user (request thread). */
    public Result solve(String examId, String sectionId) {
        access.requireExaminationForWrite(Access.id(examId));
        return solveChecked(examId, sectionId, null);
    }

    /**
     * Solve one section without an access check, for the orchestrator on a background thread:
     * {@link SolveExaminationService} checked the caller's access when the run was started.
     *
     * @param jobId the admitted job the model calls belong to; null when called from a request.
     */
    Result solveChecked(String examId, String sectionId, UUID jobId) {
        UUID examUuid = Access.id(examId);
        UUID sectionUuid = sectionId == null ? null : Access.id(sectionId);

        Examination exam = examRepository.findById(examUuid)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Exam not found"));

        // Solve lock for real sections (unassigned bucket is single-shot).
        if (sectionUuid != null) {
            OffsetDateTime now = OffsetDateTime.now();
            OffsetDateTime cutoff = now.minusSeconds(SOLVE_LOCK_TTL_SECONDS);
            int locked = sectionRepository.acquireSolveLock(sectionUuid, examUuid, now, cutoff);
            if (locked == 0) {
                return new Result("already_running", 0, 0);
            }
        }

        try {
            return doSolve(examUuid, sectionUuid, exam, jobId);
        } finally {
            releaseLock(sectionUuid);
        }
    }

    private Result doSolve(UUID examId, UUID sectionId, Examination exam, UUID jobId) {
        SolverStrategy strategy = SolverStrategies.resolve(exam.getSolverModel());
        SolveCore.PromptContext ctx =
            core.loadContext(examId, sectionId, strategy.supportsVision());

        // TaskBlocks for this section (or unassigned bucket), ordered by position.
        List<TaskBlock> taskEntities = sectionId != null
            ? taskRepository.findByExamIdAndSectionIdOrderByPositionAsc(examId, sectionId)
            : taskRepository.findByExamIdAndSectionIdIsNullOrderByPositionAsc(examId);
        List<Prompts.TaskBlockPromptInfo> tasks = new ArrayList<>();
        for (TaskBlock t : taskEntities) tasks.add(core.toTaskBlockInfo(t));
        if (tasks.isEmpty()) {
            return new Result("no_tasks", 0, 0);
        }

        // Refuses a retired model (410, non-transient) before anything is sent.
        SolveCore.ModelCall call = new SolveCore.ModelCall(StrategyModels.of(strategy), jobId, exam.getCourseId());
        String systemPrompt = core.systemPrompt(exam);

        // First pass: ask for everything.
        SolveCore.AskResult first = core.askForAnswers(call, systemPrompt, ctx, tasks, null);
        List<Map<String, Object>> allAnswers = new ArrayList<>(first.answers());
        String model = first.model();

        // Second pass: re-ask only for omitted task ids.
        Set<String> answeredIds = new HashSet<>();
        for (Map<String, Object> a : allAnswers) answeredIds.add((String) a.get("task_id"));
        List<Prompts.TaskBlockPromptInfo> missing = new ArrayList<>();
        for (Prompts.TaskBlockPromptInfo t : tasks) if (!answeredIds.contains(t.id())) missing.add(t);
        if (!missing.isEmpty()) {
            try {
                SolveCore.AskResult retry = core.askForAnswers(
                    call, systemPrompt, ctx, missing,
                    "IMPORTANT: You omitted answers for " + missing.size()
                        + " task(s) previously. Provide an answer for every listed task id this time."
                );
                Set<String> wanted = new HashSet<>();
                for (Prompts.TaskBlockPromptInfo t : missing) wanted.add(t.id());
                for (Map<String, Object> a : retry.answers()) {
                    String id = (String) a.get("task_id");
                    if (wanted.contains(id) && !answeredIds.contains(id)) {
                        allAnswers.add(a);
                        answeredIds.add(id);
                    }
                }
                if (model == null || model.isEmpty()) model = retry.model();
            } catch (RuntimeException ignored) {
                // fall through; persist what we have
            }
        }

        // If the user unconfirmed the section while we were solving, drop on the floor.
        if (sectionId != null) {
            Section confirm = sectionRepository.findById(sectionId).orElse(null);
            if (confirm == null || confirm.getConfirmedAt() == null) {
                return new Result("section_unconfirmed", tasks.size(), 0);
            }
        }

        Map<String, Prompts.TaskBlockPromptInfo> byId = new HashMap<>();
        for (Prompts.TaskBlockPromptInfo t : tasks) byId.put(t.id(), t);

        List<AIAnswer> rows = new ArrayList<>();
        for (Map<String, Object> a : allAnswers) {
            Prompts.TaskBlockPromptInfo task = byId.get((String) a.get("task_id"));
            if (task == null) continue;
            rows.add(core.toAnswerRow(task, examId, a, call.providerName(), model));
        }

        if (rows.size() < tasks.size()) {
            // Answers that match no task are dropped; log what came back so a model that
            // mangles the ids (or returns nothing) is visible instead of a bare "0/N answered".
            // Only the shape of the returned ids: the raw values are model output and may be exam text.
            log.warn("solve[{}] section {}: {} of {} tasks answered by {} ({} answers returned, ids: {})",
                examId, sectionId, rows.size(), tasks.size(), model, allAnswers.size(), idShapes(allAnswers));
        }
        core.replaceAnswers(examId, rows);
        return new Result("ok", tasks.size(), rows.size());
    }

    private void releaseLock(UUID sectionId) {
        if (sectionId == null) return;
        try {
            sectionRepository.releaseSolveLock(sectionId);
        } catch (RuntimeException ignored) {}
    }
}
