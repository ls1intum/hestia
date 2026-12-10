package de.tum.cit.hestia.assessment.grading;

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
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.sse.SseHub;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.AnswerOption;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.core.OrgContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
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

    public AiGradingService(TaskBlockRepository tasks, AIAnswerRepository answers, GradeRepository grades,
                            GradeService gradeService, LlmGateway gateway, LlmJobs jobs, Access access, SseHub sse,
                            @Qualifier("solverExecutor") Executor executor) {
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
     * an external judge needs consent (428, at admission). Nothing to grade is a no-op.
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
        UUID jobId = jobs.admit(MODULE, PURPOSE, exam.getCourseId(), model);
        dispatch(examId, judge, jobId);
        return new Plan(judge.id(), gradable);
    }

    /**
     * Grade right after a full solve, with the default judge, in the solve's job (the background
     * thread has no logged-in user). Does nothing when no task has a reference answer.
     */
    public void startAfterSolve(UUID examId, UUID solveJobId) {
        try {
            if (!gradable(examId).isEmpty()) {
                dispatch(examId, judge(null), solveJobId);
            }
        } catch (RuntimeException e) {
            log.warn("ai-grade[{}] could not start after the solve: {}", examId, e.toString());
        }
    }

    static SolverStrategy judge(String id) {
        return SolverStrategies.resolve(id == null || id.isBlank() ? SolverStrategies.DEFAULT_ID : id);
    }

    private void dispatch(UUID examId, SolverStrategy judge, UUID jobId) {
        CompletableFuture.runAsync(OrgContext.wrap(() -> run(examId, judge, jobId)), executor);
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

    void run(UUID examId, SolverStrategy judge, UUID jobId) {
        int graded = 0;
        List<Item> items;
        try {
            items = gradable(examId);
        } catch (RuntimeException e) {
            log.error("ai-grade[{}] could not load the exam", examId, e);
            return;
        }
        ModelRef model = StrategyModels.of(judge);
        for (Item item : items) {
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
                if (gradeService.recordAiGrade(item.task().getId(), item.answer().getId(), score, rationale, judge.id())) {
                    graded++;
                    sse.progress(examId);
                }
            } catch (ConsentRequiredException e) {
                log.warn("ai-grade[{}] stopped: consent withdrawn", examId);
                break;
            } catch (RuntimeException e) {
                log.error("ai-grade[{}] task {} failed: {}", examId, item.task().getId(), e.toString());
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
