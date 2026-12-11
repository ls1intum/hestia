package de.tum.cit.hestia.assessment.grading;

import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.ConsentRequiredException;
import de.tum.cit.hestia.ai.LlmContent;
import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmJobs;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.ModelRef;
import de.tum.cit.hestia.assessment.ai.SolverStrategies;
import de.tum.cit.hestia.assessment.ai.SolverStrategy;
import de.tum.cit.hestia.assessment.ai.StrategyModels;
import de.tum.cit.hestia.assessment.error.ApiException;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.sse.SseHub;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.AnswerOption;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.core.OrgContext;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Grades an exam's AI answers against the tasks' reference answers with an LLM judge (a model of
 * the solver catalog, TUM's {@code qwen4-35b-a3b} by default). One call per task with a current
 * answer, a reference answer and points; tasks a person already graded are left alone. Runs on the
 * solver pool and announces every grade over SSE ({@code progress}).
 */
@Service
public class AiGradingService {

    private static final Logger log = LoggerFactory.getLogger(AiGradingService.class);

    static final String MODULE = "assessment";
    static final String PURPOSE = "exam-grade";

    private final TaskBlockRepository tasks;
    private final AIAnswerRepository answers;
    private final GradeRepository grades;
    private final GradeService gradeService;
    private final LlmGateway gateway;
    private final LlmJobs jobs;
    private final Access access;
    private final SseHub sse;
    private final Executor executor;
    private final ExaminationRepository exams;

    public AiGradingService(TaskBlockRepository tasks, AIAnswerRepository answers, GradeRepository grades,
                            GradeService gradeService, LlmGateway gateway, LlmJobs jobs, Access access, SseHub sse,
                            @Qualifier("solverExecutor") Executor executor, ExaminationRepository exams) {
        this.exams = exams;
        this.tasks = tasks;
        this.answers = answers;
        this.grades = grades;
        this.gradeService = gradeService;
        this.gateway = gateway;
        this.jobs = jobs;
        this.access = access;
        this.sse = sse;
        this.executor = executor;
    }

    /** What a start dispatched: the judge and how many tasks it will grade (0 = nothing to do). */
    public record Plan(String judgeModel, int tasks) {}

    /**
     * Start AI grading on the caller's request. Needs write access and the exam in {@code grading};
     * an external judge needs consent (428, at admission). Nothing to grade is a no-op. Refused (409)
     * while another run holds the exam or a solution read is still writing the reference answers.
     */
    public Plan start(UUID examId, String judgeModelId) {
        Examination exam = access.requireExaminationForWrite(examId);
        if (!"grading".equals(exam.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "AI grading is only possible while the exam is being graded.");
        }
        SolverStrategy judge = judge(judgeModelId);
        // A retired judge is refused here (410), before anything is admitted.
        ModelRef model = StrategyModels.of(judge);
        int gradable = gradable(examId).size();
        if (gradable == 0) {
            return new Plan(judge.id(), 0);
        }
        UUID runId = UUID.randomUUID();
        if (!acquire(examId, runId)) {
            throw new ApiException(HttpStatus.CONFLICT, solutionReadRunning(examId)
                ? "The model solution is still being read."
                : "AI grading is already running for this exam.");
        }
        UUID jobId;
        try {
            jobId = jobs.admit(MODULE, PURPOSE, exam.getCourseId(), model);
        } catch (RuntimeException e) {
            release(examId, runId);
            throw e;
        }
        // LlmJobs cannot take an admission back, so a run the pool refuses still counts as a job.
        if (!dispatch(examId, runId, judge, jobId)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI grading is busy. Please try again in a moment.");
        }
        return new Plan(judge.id(), gradable);
    }

    private boolean solutionReadRunning(UUID examId) {
        return exams.findById(examId)
            .map(e -> "parsing".equals(e.getSolutionStatus()) && !e.solutionReadStale(OffsetDateTime.now()))
            .orElse(false);
    }

    /**
     * Grade right after a full solve, with the default judge, in the solve's job (the background
     * thread has no logged-in user). Does nothing when no task has a reference answer. While a
     * solution read is running the exam cannot be acquired; the read starts the grading once it is
     * done ({@link #startAfterSolutionRead}).
     */
    public void startAfterSolve(UUID examId, UUID solveJobId) {
        startInBackground(examId, solveJobId, () -> judge(null), "the solve");
    }

    /**
     * Grade right after a solution read finished, if the exam is being graded: a solve may have
     * finished during the read and could not start its grading, or the reference answers just
     * changed under earlier AI grades. Runs in the read's job (its {@code exam-solution} job, or the
     * {@code exam-parse} job of the parse that started the read) rather than a new {@code exam-grade}
     * job, as {@link #startAfterSolve} runs in the solve's: the background thread has no logged-in
     * user to admit one for. The judge is the one of the exam's latest AI grade ({@link #previousJudge}).
     */
    public void startAfterSolutionRead(UUID examId, UUID readJobId) {
        startInBackground(examId, readJobId, () -> previousJudge(examId), "the solution read");
    }

    /**
     * The judge of the exam's most recent AI grade, so a regrade keeps the judge a teacher chose; the
     * default when there is none, or when it was retired or is an external model (its consent cannot
     * be asked for in the background).
     */
    SolverStrategy previousJudge(UUID examId) {
        String id = grades.findByExamId(examId).stream()
            .filter(g -> g.isAutoGraded() && g.getGraderModel() != null && g.getUpdatedAt() != null)
            .max(java.util.Comparator.comparing(Grade::getUpdatedAt))
            .map(Grade::getGraderModel)
            .orElse(null);
        SolverStrategy judge = judge(id);
        if (judge.providerKind() == de.tum.cit.hestia.assessment.ai.ProviderKind.RETIRED
            || StrategyModels.of(judge).external()) {
            return judge(null);
        }
        return judge;
    }

    private void startInBackground(UUID examId, UUID jobId, java.util.function.Supplier<SolverStrategy> judge,
                                   String after) {
        try {
            if (gradable(examId).isEmpty()) {
                return;
            }
            SolverStrategy chosen = judge.get();
            UUID runId = UUID.randomUUID();
            if (acquire(examId, runId)) {
                dispatch(examId, runId, chosen, jobId);
            }
        } catch (RuntimeException e) {
            log.warn("ai-grade[{}] could not start after {}: {}", examId, after, AiExceptions.describe(e));
        }
    }

    static SolverStrategy judge(String id) {
        return SolverStrategies.resolve(id == null || id.isBlank() ? SolverStrategies.DEFAULT_ID : id);
    }

    /** One grading run per exam at a time; a run that never finished is taken over. */
    private boolean acquire(UUID examId, UUID runId) {
        OffsetDateTime now = OffsetDateTime.now();
        boolean acquired = exams.acquireAiGrading(examId, runId, now, now.minus(Examination.AI_GRADING_STALE_AFTER),
            now.minus(Examination.SOLUTION_READ_STALE_AFTER)) > 0;
        if (acquired) sse.examUpdated(examId);
        return acquired;
    }

    private void release(UUID examId, UUID runId) {
        try {
            exams.releaseAiGrading(examId, runId);
            sse.examUpdated(examId);
        } catch (RuntimeException e) {
            log.error("ai-grade[{}] could not release the exam: {}", examId, e.toString());
        }
    }

    /** Queue the run; false (and the exam released) when the pool refuses it. */
    private boolean dispatch(UUID examId, UUID runId, SolverStrategy judge, UUID jobId) {
        try {
            CompletableFuture.runAsync(OrgContext.wrap(() -> run(examId, runId, judge, jobId)), executor);
            return true;
        } catch (RejectedExecutionException e) {
            log.error("ai-grade[{}] could not be queued: {}", examId, e.toString());
            release(examId, runId);
            return false;
        }
    }

    /** A task the judge can grade, with the answer it grades. */
    record Item(TaskBlock task, AIAnswer answer) {}

    /**
     * Tasks with points, a reference answer and a current answer that no person has graded yet. A
     * choice task with marked correct options is left out: it is graded exactly against the key.
     */
    List<Item> gradable(UUID examId) {
        Map<UUID, AIAnswer> answerByTask = answers.findByExamId(examId).stream()
            .collect(Collectors.toMap(AIAnswer::getTaskId, Function.identity(), (a, b) -> a));
        Set<UUID> humanGraded = new HashSet<>();
        for (Grade g : grades.findByExamId(examId)) {
            if (!g.isAutoGraded()) humanGraded.add(g.getAnswer().getId());
        }
        List<Item> items = new ArrayList<>();
        for (TaskBlock t : tasks.findByExamIdOrderByPositionAsc(examId)) {
            AIAnswer a = answerByTask.get(t.getId());
            if (a == null || humanGraded.contains(a.getId()) || t.getPoints() == null
                || t.getReferenceAnswer() == null || t.getReferenceAnswer().isBlank() || hasAnswerKey(t)) {
                continue;
            }
            items.add(new Item(t, a));
        }
        return items;
    }

    private static boolean hasAnswerKey(TaskBlock t) {
        return !"text".equals(t.getType()) && t.getOptions() != null
            && t.getOptions().stream().anyMatch(AnswerOption::isCorrect);
    }

    void run(UUID examId, UUID runId, SolverStrategy judge, UUID jobId) {
        try {
            grade(examId, runId, judge, jobId);
        } finally {
            release(examId, runId);
        }
    }

    private void grade(UUID examId, UUID runId, SolverStrategy judge, UUID jobId) {
        int graded = 0;
        List<Item> items;
        try {
            items = gradable(examId);
        } catch (RuntimeException e) {
            log.error("ai-grade[{}] could not load the exam: {}", examId, AiExceptions.describe(e));
            return;
        }
        ModelRef model = StrategyModels.of(judge);
        for (Item item : items) {
            // A re-solve, a finished exam or a run that took over makes the remaining calls pointless.
            // Renewing the lease per task keeps a long run from counting as one that never finished.
            if (exams.renewAiGrading(examId, runId, OffsetDateTime.now()) == 0) {
                log.info("ai-grade[{}] stopped: the exam is no longer being graded by this run", examId);
                break;
            }
            try {
                LlmResponse res = gateway.chat(LlmRequest.of(MODULE, PURPOSE, JudgePrompts.userPrompt(item.task(), item.answer()))
                    .withModel(model)
                    .withSystem(JudgePrompts.SYSTEM_PROMPT)
                    .withTool(new LlmContent.Tool(JudgePrompts.TOOL_NAME, JudgePrompts.TOOL_DESCRIPTION, JudgePrompts.schema()))
                    .inJob(jobId));
                Map<String, Object> args = res.toolArgs() == null ? Map.of() : res.toolArgs();
                BigDecimal score = JudgePrompts.score(args.get("score"), item.task().getPoints());
                if (score == null) {
                    log.warn("ai-grade[{}] task {}: the judge returned no score", examId, item.task().getId());
                    continue;
                }
                String rationale = args.get("rationale") instanceof String s && !s.isBlank() ? s.trim() : null;
                if (gradeService.recordAiGrade(item.task().getId(), item.answer().getId(), runId, score, rationale,
                        judge.id())) {
                    graded++;
                    sse.progress(examId);
                }
            } catch (ConsentRequiredException e) {
                log.warn("ai-grade[{}] stopped: consent withdrawn", examId);
                break;
            } catch (RuntimeException e) {
                // Not the message: a provider error carries the provider's response body.
                log.error("ai-grade[{}] task {} failed: {}", examId, item.task().getId(), AiExceptions.describe(e));
            }
        }
        log.info("ai-grade[{}] graded {} of {} tasks with {}", examId, graded, items.size(), judge.id());
        try {
            sse.examUpdated(examId);
        } catch (RuntimeException ignored) {
            // best-effort notification
        }
    }
}
