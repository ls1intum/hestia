package de.tum.cit.hestia.assessment.solve;

import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.ConsentApi;
import de.tum.cit.hestia.ai.ConsentRequiredException;
import de.tum.cit.hestia.ai.ConsentScope;
import de.tum.cit.hestia.ai.LlmJobs;
import de.tum.cit.hestia.ai.ModelRef;
import de.tum.cit.hestia.assessment.ai.SolverStrategies;
import de.tum.cit.hestia.assessment.ai.StrategyModels;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.grading.AiGradingService;
import de.tum.cit.hestia.assessment.examination.EvaluationRun;
import de.tum.cit.hestia.assessment.examination.EvaluationRunRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.assessment.sse.SseHub;
import de.tum.cit.hestia.core.OrgContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;

/**
 * Port of supabase/functions/solve-exam/index.ts. Orchestrates per-section
 * solves with a small concurrency budget so we stay under the AI gateway's
 * per-trace rate window.
 *
 * The HTTP request returns immediately with the dispatch plan; actual work
 * happens on the {@code solverExecutor} pool.
 */
@Service
public class SolveExaminationService {

    private static final Logger log = LoggerFactory.getLogger(SolveExaminationService.class);

    private static final int MAX_CONCURRENT = 2;
    private static final int MAX_REQUEUE_ATTEMPTS = 3;

    private final ExaminationRepository examRepository;
    private final TaskBlockRepository taskRepository;
    private final AIAnswerRepository taskAnswerRepository;
    private final EvaluationRunRepository evaluationRunRepository;
    private final SolveSectionService sectionService;
    private final Executor solverExecutor;
    private final Access access;
    private final SseHub sse;
    private final LlmJobs jobs;
    private final ConsentApi consents;
    private final AiGradingService aiGrading;

    public SolveExaminationService(
        ExaminationRepository examRepository,
        TaskBlockRepository taskRepository,
        AIAnswerRepository taskAnswerRepository,
        EvaluationRunRepository evaluationRunRepository,
        SolveSectionService sectionService,
        @Qualifier("solverExecutor") Executor solverExecutor,
        Access access,
        SseHub sse,
        LlmJobs jobs,
        ConsentApi consents,
        AiGradingService aiGrading
    ) {
        this.aiGrading = aiGrading;
        this.examRepository = examRepository;
        this.taskRepository = taskRepository;
        this.taskAnswerRepository = taskAnswerRepository;
        this.evaluationRunRepository = evaluationRunRepository;
        this.sectionService = sectionService;
        this.solverExecutor = solverExecutor;
        this.access = access;
        this.sse = sse;
        this.jobs = jobs;
        this.consents = consents;
    }

    public record DispatchPlan(int sections, int tasks) {}

    /**
     * Synchronous prep + ownership check. After the row resets the orchestrator
     * is kicked off asynchronously and this method returns the plan to the
     * caller, mirroring the edge function's "return early, keep working"
     * behavior.
     */
    public DispatchPlan startEvaluation(String examId) {
        UUID examUuid = Access.id(examId);
        Examination exam = access.requireExaminationForWrite(examUuid);

        String solverModel = exam.getSolverModel() != null ? exam.getSolverModel() : SolverStrategies.DEFAULT_ID;
        // A retired model is refused here (410), before anything is touched.
        ModelRef model = StrategyModels.of(SolverStrategies.resolve(solverModel));

        // Refuse an over-limit caller, and one who has not consented to an external model,
        // before the resets below touch anything: this method deletes prior answers (and their
        // cascading grades) on its way to dispatch, so a late 429/428 would leave the exam
        // wiped and stuck in `evaluating`. The job itself is admitted at the actual dispatch,
        // so a no-op CAS or a task-less exam costs the caller nothing.
        jobs.check(SolveCore.PURPOSE);
        if (model.external() && !consents.status(ConsentScope.EXTERNAL_MODELS).granted()) {
            throw new ConsentRequiredException(ConsentScope.EXTERNAL_MODELS);
        }

        // The compare-and-set has to happen BEFORE the destructive resets below, so
        // a stale dispatch bails without wiping answers — see startEvaluating.
        if (examRepository.startEvaluating(examUuid, solverModel) == 0) {
            return new DispatchPlan(0, 0);
        }
        // An AI grading run of the previous answers stops at its next task; let the grading after
        // this solve start right away instead of waiting for that run to go stale.
        examRepository.clearAiGrading(examUuid);
        sse.examUpdated(examUuid);

        // Reset previous answers so progress starts at 0/N. Their grades cascade
        // because each grade belongs to the answer it evaluated.
        taskAnswerRepository.deleteByExamId(examUuid);
        recordRun(exam, solverModel);

        List<TaskBlock> taskRows = taskRepository.findByExamIdOrderByPositionAsc(examUuid);
        int totalTaskBlocks = taskRows.size();
        if (totalTaskBlocks == 0) {
            examRepository.updateStatus(examUuid, "grading");
            sse.examUpdated(examUuid);
            return new DispatchPlan(0, 0);
        }

        // Build dispatch buckets in stable order.
        List<String> sectionIds = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        boolean hasUnassigned = false;
        for (TaskBlock t : taskRows) {
            UUID sid = t.getSectionId();
            if (sid == null) hasUnassigned = true;
            else if (seen.add(sid.toString())) sectionIds.add(sid.toString());
        }
        List<String> bucketSectionIds = new ArrayList<>(sectionIds);
        if (hasUnassigned) bucketSectionIds.add(null);

        // Hand off to the orchestrator and return immediately. Submitted to the
        // executor explicitly — a self-invoked @Async method bypasses Spring's
        // proxy and would run the whole solve on this request thread.
        UUID jobId;
        try {
            jobId = jobs.admit(SolveCore.MODULE, SolveCore.PURPOSE, exam.getCourseId(), model);
        } catch (RuntimeException e) {
            // Only a race (two starts passing the check together) can get here, but the
            // exam was already reset: do not leave it stuck in `evaluating`.
            examRepository.markSolveFailed(examUuid, e.getMessage());
            sse.examUpdated(examUuid);
            throw e;
        }
        CompletableFuture.runAsync(
            OrgContext.wrap(() -> dispatch(examId, jobId, bucketSectionIds, totalTaskBlocks, taskRows)),
            solverExecutor
        );

        return new DispatchPlan(bucketSectionIds.size(), totalTaskBlocks);
    }

    /**
     * Record which model is about to answer this examination, how hard it was
     * asked to think, and when — QA7.
     *
     * <p>An examination has at most one run, so this replaces any previous one:
     * the resets just above threw away the answers a prior run would explain.
     * ExamLense sends no reasoning parameter, so the level stored is the pinned
     * model's own documented default.
     */
    private void recordRun(Examination exam, String solverModel) {
        evaluationRunRepository.deleteByExamId(exam.getId());
        EvaluationRun run = new EvaluationRun();
        run.setExamId(exam.getId());
        run.setSolverModel(solverModel);
        run.setThinkingLevel(SolverStrategies.resolve(solverModel).defaultThinking());
        evaluationRunRepository.save(run);
    }

    private void dispatch(
        String examId, UUID jobId,
        List<String> sectionIds, int totalTaskBlocks,
        List<TaskBlock> allTaskBlockRows
    ) {
        try {
            runDispatch(examId, jobId, sectionIds, totalTaskBlocks, allTaskBlockRows);
        } catch (Exception e) {
            log.error("solve-exam dispatch crashed for {}", examId, e);
            try {
                UUID examUuid = Access.id(examId);
                examRepository.markSolveFailed(examUuid, e.getMessage());
                sse.examUpdated(examUuid);
            } catch (Exception ignored) {}
        }
    }

    private void runDispatch(
        String examId, UUID jobId,
        List<String> sectionIds, int totalTaskBlocks,
        List<TaskBlock> allTaskBlockRows
    ) throws InterruptedException {
        UUID examUuid = Access.id(examId);
        Semaphore slots = new Semaphore(MAX_CONCURRENT);

        joinAll(dispatchAll(slots, examId, jobId, sectionIds));

        // Verify completion: some sections may have returned empty or partial
        // answer arrays.
        long answered = taskAnswerRepository.countByExamId(examUuid);
        if (answered >= totalTaskBlocks) {
            // Compare-and-set: a since-cancelled exam sits in `ready`, so this
            // matches no row instead of dragging it into `grading`.
            boolean done = examRepository.updateStatusIfCurrent(examUuid, "evaluating", "grading") > 0;
            sse.examUpdated(examUuid);
            if (done) aiGrading.startAfterSolve(examUuid, jobId);
            return;
        }

        // One targeted sweep: redispatch sections that still have missing answers.
        Set<UUID> answeredIds = new HashSet<>();
        for (AIAnswer a : taskAnswerRepository.findByExamId(examUuid)) {
            answeredIds.add(a.getTaskId());
        }
        Set<String> missingSections = new LinkedHashSet<>();
        boolean missingUnassigned = false;
        for (TaskBlock t : allTaskBlockRows) {
            if (!answeredIds.contains(t.getId())) {
                UUID sid = t.getSectionId();
                if (sid == null) missingUnassigned = true;
                else missingSections.add(sid.toString());
            }
        }
        List<String> sweepIds = new ArrayList<>(missingSections);
        if (missingUnassigned) sweepIds.add(null);
        if (sweepIds.isEmpty()) return;

        joinAll(dispatchAll(slots, examId, jobId, sweepIds));

        long finalCount = taskAnswerRepository.countByExamId(examUuid);
        if (finalCount >= totalTaskBlocks) {
            // Same compare-and-set guard as above.
            if (examRepository.updateStatusIfCurrent(examUuid, "evaluating", "grading") > 0) {
                aiGrading.startAfterSolve(examUuid, jobId);
            }
        } else {
            // markSolveFailed is itself guarded on status='evaluating', so a user
            // cancel (now `ready`, error cleared) isn't clobbered back to `failed`.
            examRepository.markSolveFailed(examUuid,
                "Evaluation incomplete: " + finalCount + "/" + totalTaskBlocks + " tasks answered");
        }
        sse.examUpdated(examUuid);
    }

    /**
     * Submit one solve per section, acquiring a concurrency permit BEFORE
     * handing the work to the pool. This keeps at most {@link #MAX_CONCURRENT}
     * pool threads busy — queued sections wait here on the dispatcher thread
     * instead of each hoarding a pool thread blocked on the semaphore (the
     * pool is shared with parse jobs).
     */
    private List<CompletableFuture<Void>> dispatchAll(
        Semaphore slots, String examId, UUID jobId, List<String> sectionIds
    ) throws InterruptedException {
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (String sid : sectionIds) {
            slots.acquire();
            futures.add(CompletableFuture.runAsync(OrgContext.wrap(() -> {
                try {
                    solveWithRetry(examId, jobId, sid);
                } finally {
                    slots.release();
                }
            }), solverExecutor));
        }
        return futures;
    }

    /** Solve one section, retrying transient failures with exponential backoff. */
    private void solveWithRetry(String examId, UUID jobId, String sectionId) {
        String label = sectionId == null ? "_unassigned" : sectionId;
        for (int attempt = 0; ; attempt++) {
            try {
                sectionService.solveChecked(examId, sectionId, jobId);
                return;
            } catch (RuntimeException e) {
                if (attempt >= MAX_REQUEUE_ATTEMPTS || !AiExceptions.isTransient(e)) {
                    log.error("solve-section {} failed permanently: {}", label, e.getMessage());
                    return;
                }
                long backoff = 500L * (1L << attempt);
                log.warn("solve-section {} -> retry in {}ms (attempt {}): {}",
                    label, backoff, attempt + 1, e.getMessage());
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private static void joinAll(List<CompletableFuture<Void>> futures) {
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
    }
}
