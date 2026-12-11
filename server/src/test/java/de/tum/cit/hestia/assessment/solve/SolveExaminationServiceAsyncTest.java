package de.tum.cit.hestia.assessment.solve;

import de.tum.cit.hestia.ai.ConsentApi;
import de.tum.cit.hestia.ai.ConsentScope;
import de.tum.cit.hestia.ai.LlmJobs;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.examination.EvaluationRunRepository;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.grading.AiGradingService;
import de.tum.cit.hestia.assessment.section.SectionRepository;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.assessment.sse.SseHub;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Contract test for the fire-and-forget dispatch: {@code startEvaluation}
 * must return while section solving is still running (a regression here means
 * the HTTP request thread blocks for the whole exam solve — the old @Async
 * self-invocation bug), and the orchestrator must still finalize the exam.
 */
class SolveExaminationServiceAsyncTest {

    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final AiGradingService aiGrading = mock(AiGradingService.class);

    private static LlmJobs jobs() {
        LlmJobs jobs = mock(LlmJobs.class);
        when(jobs.admit(any(), any(), any(), any())).thenReturn(UUID.randomUUID());
        return jobs;
    }

    private static ConsentApi consents() {
        ConsentApi consents = mock(ConsentApi.class);
        when(consents.status(ConsentScope.EXTERNAL_MODELS))
            .thenReturn(new ConsentApi.Status(ConsentScope.EXTERNAL_MODELS, true, "v", "GRANTED", null));
        return consents;
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void startEvaluationReturnsWhileSolvingIsStillRunning() throws Exception {
        ExaminationRepository examRepository = mock(ExaminationRepository.class);
        SectionRepository sectionRepository = mock(SectionRepository.class);
        TaskBlockRepository taskRepository = mock(TaskBlockRepository.class);
        AIAnswerRepository answerRepository = mock(AIAnswerRepository.class);
        SolveSectionService sectionService = mock(SolveSectionService.class);
        SseHub sse = mock(SseHub.class);
        Access access = mock(Access.class);

        UUID examId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Examination exam = new Examination();
        exam.setCreatedBy(ownerId);
        when(access.requireExaminationForWrite(examId)).thenReturn(exam);

        TaskBlock task = new TaskBlock();
        task.setExamId(examId);
        task.setSectionId(UUID.randomUUID());
        when(taskRepository.findByExamIdOrderByPositionAsc(examId)).thenReturn(List.of(task));

        CountDownLatch solveStarted = new CountDownLatch(1);
        CountDownLatch releaseSolve = new CountDownLatch(1);
        when(sectionService.solveChecked(any(), any(), any())).thenAnswer(inv -> {
            solveStarted.countDown();
            releaseSolve.await(5, TimeUnit.SECONDS);
            return new SolveSectionService.Result("ok", 1, 1);
        });
        when(answerRepository.countByExamId(examId)).thenReturn(1L);
        when(answerRepository.findByExamId(examId)).thenReturn(List.of());
        // startEvaluating is a compare-and-set: 1 row means we won it. Must be stubbed —
        // an unstubbed int mock returns 0, which the service reads as "cancelled, bail".
        when(examRepository.startEvaluating(any(), any())).thenReturn(1);

        SolveExaminationService service = new SolveExaminationService(
            examRepository, taskRepository, answerRepository,
            mock(EvaluationRunRepository.class),
            sectionService, executor, access, sse, jobs(), consents(), aiGrading);
        when(examRepository.updateStatusIfCurrent(examId, "evaluating", "grading")).thenReturn(1);

        SolveExaminationService.DispatchPlan plan = service.startEvaluation(examId.toString());

        // startEvaluation already returned; the solve must still be blocked.
        assertThat(plan.sections()).isEqualTo(1);
        assertThat(plan.tasks()).isEqualTo(1);
        assertThat(solveStarted.await(2, TimeUnit.SECONDS))
            .as("section solve should have been dispatched to the pool")
            .isTrue();
        assertThat(releaseSolve.getCount())
            .as("startEvaluation returned while the solve was still in flight")
            .isEqualTo(1);

        // Let the orchestrator finish and verify it finalized the exam via CAS.
        releaseSolve.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        verify(examRepository).updateStatusIfCurrent(examId, "evaluating", "grading");
        verify(answerRepository).deleteByExamId(examId);
        // A finished solve hands the exam to the AI judge, in the solve's job.
        verify(aiGrading).startAfterSolve(eq(examId), any());
    }

    @Test
    void examWithNoTaskBlocksIsFinalizedImmediately() {
        ExaminationRepository examRepository = mock(ExaminationRepository.class);
        SectionRepository sectionRepository = mock(SectionRepository.class);
        TaskBlockRepository taskRepository = mock(TaskBlockRepository.class);
        AIAnswerRepository answerRepository = mock(AIAnswerRepository.class);
        SolveSectionService sectionService = mock(SolveSectionService.class);
        SseHub sse = mock(SseHub.class);
        Access access = mock(Access.class);

        UUID examId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Examination exam = new Examination();
        exam.setCreatedBy(ownerId);
        when(access.requireExaminationForWrite(examId)).thenReturn(exam);
        when(taskRepository.findByExamIdOrderByPositionAsc(examId)).thenReturn(List.of());
        // See the CAS note above: without this the service bails before finalizing.
        when(examRepository.startEvaluating(any(), any())).thenReturn(1);

        SolveExaminationService service = new SolveExaminationService(
            examRepository, taskRepository, answerRepository,
            mock(EvaluationRunRepository.class),
            sectionService, executor, access, sse, jobs(), consents(), aiGrading);

        SolveExaminationService.DispatchPlan plan = service.startEvaluation(examId.toString());

        assertThat(plan.sections()).isZero();
        assertThat(plan.tasks()).isZero();
        verify(examRepository).updateStatus(examId, "grading");
    }
}
