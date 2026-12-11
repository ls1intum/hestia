package de.tum.cit.hestia.assessment.grading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmJobs;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.Provider;
import de.tum.cit.hestia.assessment.ai.SolverStrategies;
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
import de.tum.cit.hestia.core.CurrentUser;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

/** The AI judge: clamps scores, never overrides a person's grade, and writes only while grading. */
class AiGradingServiceTest {

    private static final UUID EXAM = UUID.randomUUID();
    private static final UUID RUN = UUID.randomUUID();

    private final TaskBlockRepository tasks = mock(TaskBlockRepository.class);
    private final AIAnswerRepository answers = mock(AIAnswerRepository.class);
    private final GradeRepository grades = mock(GradeRepository.class);
    private final ExaminationRepository exams = mock(ExaminationRepository.class);
    private final LlmGateway gateway = mock(LlmGateway.class);
    private final LlmJobs jobs = mock(LlmJobs.class);
    private final Access access = mock(Access.class);
    private final GradeService gradeService =
        new GradeService(grades, answers, tasks, access, mock(CurrentUser.class), exams);
    private final AiGradingService service = new AiGradingService(
        tasks, answers, grades, gradeService, gateway, jobs, access, mock(SseHub.class), Runnable::run, exams);

    private TaskBlock task;
    private AIAnswer answer;
    private Examination exam;

    @BeforeEach
    void setUp() {
        exam = new Examination();
        exam.setId(EXAM);
        exam.setStatus("grading");
        task = new TaskBlock();
        task.setExamId(EXAM);
        task.setType("text");
        task.setPrompt("Explain what an HTTP status code is.");
        task.setPoints(BigDecimal.valueOf(4));
        task.setReferenceAnswer("A three-digit code that summarises the result of a request.");
        answer = new AIAnswer();
        answer.setTaskId(task.getId());
        answer.setExamId(EXAM);
        answer.setAnswerText("It tells the client how the request went.");

        when(tasks.findByExamIdOrderByPositionAsc(EXAM)).thenReturn(List.of(task));
        when(tasks.findByIdForUpdate(task.getId())).thenReturn(Optional.of(task));
        when(answers.findByExamId(EXAM)).thenReturn(List.of(answer));
        when(answers.findByTaskId(task.getId())).thenReturn(Optional.of(answer));
        when(exams.findById(EXAM)).thenReturn(Optional.of(exam));
        when(grades.findByExamId(EXAM)).thenReturn(List.of());
        when(grades.findByAnswerId(answer.getId())).thenReturn(Optional.empty());
        when(access.requireExaminationForWrite(EXAM)).thenReturn(exam);
        when(exams.acquireAiGrading(eq(EXAM), any(), any(), any(), any())).thenReturn(1);
        when(exams.aiGradingStillCurrent(eq(EXAM), any())).thenReturn(true);
        when(exams.renewAiGrading(eq(EXAM), any(), any())).thenReturn(1);
    }

    @Test
    void clampsTheScoreToTheTaskPointsAndRecordsRationaleAndJudge() {
        judgeSays(7.5, "Covers the purpose.");

        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());

        ArgumentCaptor<Grade> saved = ArgumentCaptor.forClass(Grade.class);
        verify(grades).save(saved.capture());
        Grade grade = saved.getValue();
        assertThat(grade.getScore()).isEqualByComparingTo("4");
        assertThat(grade.isAutoGraded()).isTrue();
        assertThat(grade.getRationale()).isEqualTo("Covers the purpose.");
        assertThat(grade.getGraderModel()).isEqualTo(SolverStrategies.DEFAULT_ID);
        assertThat(grade.getGradedBy()).isNull();
    }

    @Test
    void scoresAreClampedAtZeroAndUnreadableScoresSkipped() {
        assertThat(JudgePrompts.score(-2, BigDecimal.valueOf(4))).isEqualByComparingTo("0");
        assertThat(JudgePrompts.score("2.5", BigDecimal.valueOf(4))).isEqualByComparingTo("2.5");
        assertThat(JudgePrompts.score("lots", BigDecimal.valueOf(4))).isNull();
        assertThat(JudgePrompts.score(null, BigDecimal.valueOf(4))).isNull();
    }

    @Test
    void theDefaultJudgeIsTumsLogosModel() {
        judgeSays(2, "Partly right.");

        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());

        ArgumentCaptor<LlmRequest> sent = ArgumentCaptor.forClass(LlmRequest.class);
        verify(gateway).chat(sent.capture());
        assertThat(sent.getValue().model().provider()).isEqualTo(Provider.LOGOS);
        assertThat(sent.getValue().purpose()).isEqualTo("exam-grade");
        assertThat(sent.getValue().tool().name()).isEqualTo("submit_grade");
        assertThat(((de.tum.cit.hestia.ai.LlmContent.TextContent) sent.getValue().user()).text())
            .contains("maximum points: 4", "Reference answer:", task.getReferenceAnswer(), answer.getAnswerText());
    }

    @Test
    void aGradeAPersonSetIsNeverOverwritten() {
        Grade human = new Grade();
        human.setAnswer(answer);
        human.setScore(BigDecimal.ONE);
        human.setAutoGraded(false);
        when(grades.findByAnswerId(answer.getId())).thenReturn(Optional.of(human));
        judgeSays(4, "Full marks.");

        assertThat(gradeService.recordAiGrade(task.getId(), answer.getId(), RUN, BigDecimal.valueOf(4), "Full marks.", "gpt-oss-120b"))
            .isFalse();
        verify(grades, never()).save(any());

        // The run does not even ask the judge about it.
        when(grades.findByExamId(EXAM)).thenReturn(List.of(human));
        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());
        verify(gateway, never()).chat(any());
    }

    @Test
    void anEarlierAiGradeIsReplaced() {
        Grade ai = new Grade();
        ai.setAnswer(answer);
        ai.setScore(BigDecimal.ONE);
        ai.setAutoGraded(true);
        when(grades.findByAnswerId(answer.getId())).thenReturn(Optional.of(ai));
        judgeSays(3, "Mostly right.");

        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());

        verify(grades).save(ai);
        assertThat(ai.getScore()).isEqualByComparingTo("3");
    }

    @Test
    void writesNothingOnceTheRunNoLongerHoldsTheExamWhenTheJudgeAnswers() {
        // Still current before the call; meanwhile the exam left grading or a later run took over.
        when(exams.aiGradingStillCurrent(EXAM, RUN)).thenReturn(false);
        judgeSays(4, "Full marks.");

        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());

        verify(gateway).chat(any());
        verify(grades, never()).save(any());
    }

    @Test
    void startNeedsTheGradingStatus() {
        exam.setStatus("evaluating");

        assertThatThrownBy(() -> service.start(EXAM, null))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).status()).isEqualTo(HttpStatus.CONFLICT);
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());
    }

    /** Judges are compared run by run: the chosen one is called and named on every grade. */
    @Test
    void startUsesTheJudgeChosenForThisRunAndRecordsIt() {
        when(gateway.chat(any())).thenReturn(response(Map.of("score", 1, "rationale", "ok")));

        AiGradingService.Plan plan = service.start(EXAM, "qwen4-35b-a3b");

        assertThat(plan.judgeModel()).isEqualTo("qwen4-35b-a3b");
        assertThat(plan.tasks()).isEqualTo(1);
        verify(jobs).admit(eq("assessment"), eq("exam-grade"), any(), any());
        ArgumentCaptor<LlmRequest> sent = ArgumentCaptor.forClass(LlmRequest.class);
        verify(gateway).chat(sent.capture());
        assertThat(sent.getValue().model().id()).isEqualTo("Qwen/Qwen4-35B-A3B");
        ArgumentCaptor<Grade> saved = ArgumentCaptor.forClass(Grade.class);
        verify(grades).save(saved.capture());
        assertThat(saved.getValue().getGraderModel()).isEqualTo("qwen4-35b-a3b");
    }

    @Test
    void tasksWithoutReferenceAnswerAreNotGraded() {
        task.setReferenceAnswer(" ");

        assertThat(service.start(EXAM, null).tasks()).isZero();
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());
        verify(gateway, never()).chat(any());
    }

    @Test
    void aChoiceTaskWithAnAnswerKeyIsLeftToTheExactGrading() {
        task.setType("single_choice");
        task.setOptions(List.of(new AnswerOption("a", "Yes", true), new AnswerOption("b", "No", false)));

        assertThat(service.start(EXAM, null).tasks()).isZero();
        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());
        verify(gateway, never()).chat(any());
    }

    @Test
    void aChoiceTaskWithoutAnAnswerKeyIsJudged() {
        task.setType("single_choice");
        task.setOptions(List.of(new AnswerOption("a", "Yes", false), new AnswerOption("b", "No", false)));
        judgeSays(4, "Matches the solution.");

        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());

        verify(gateway).chat(any());
    }

    @Test
    void aSecondStartWhileARunHoldsTheExamIsRefused() {
        when(exams.acquireAiGrading(eq(EXAM), any(), any(), any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.start(EXAM, null))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).status()).isEqualTo(HttpStatus.CONFLICT);
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());
        verify(gateway, never()).chat(any());
    }

    @Test
    void aRunStopsCallingTheJudgeOnceItNoLongerHoldsTheExamAndReleasesIt() {
        when(exams.renewAiGrading(eq(EXAM), any(), any())).thenReturn(0);
        judgeSays(4, "Full marks.");

        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());

        verify(gateway, never()).chat(any());
        verify(exams).releaseAiGrading(EXAM, RUN);
    }

    @Test
    void aRefusedAdmissionReleasesTheExam() {
        when(jobs.admit(anyString(), anyString(), any(), any())).thenThrow(new IllegalStateException("limit"));

        assertThatThrownBy(() -> service.start(EXAM, null)).isInstanceOf(IllegalStateException.class);
        verify(exams).releaseAiGrading(eq(EXAM), any());
    }

    @Test
    void startIsRefusedWhileANewModelSolutionIsBeingRead() {
        // The acquire itself refuses (its SQL checks the read); the service only names the reason.
        when(exams.acquireAiGrading(eq(EXAM), any(), any(), any(), any())).thenReturn(0);
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionStatus", "parsing");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionStartedAt", java.time.OffsetDateTime.now());

        assertThatThrownBy(() -> service.start(EXAM, null))
            .isInstanceOf(ApiException.class)
            .hasMessageContaining("still being read")
            .extracting(e -> ((ApiException) e).status()).isEqualTo(HttpStatus.CONFLICT);
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());
    }

    @Test
    void theAcquireHonoursTheStaleTimesOfBothRuns() {
        when(gateway.chat(any())).thenReturn(response(Map.of("score", 1, "rationale", "ok")));
        java.time.OffsetDateTime before = java.time.OffsetDateTime.now();

        service.start(EXAM, null);

        ArgumentCaptor<java.time.OffsetDateTime> now = ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
        ArgumentCaptor<java.time.OffsetDateTime> cutoff = ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
        ArgumentCaptor<java.time.OffsetDateTime> readCutoff = ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
        verify(exams).acquireAiGrading(eq(EXAM), any(), now.capture(), cutoff.capture(), readCutoff.capture());
        assertThat(now.getValue()).isAfterOrEqualTo(before);
        assertThat(cutoff.getValue()).isEqualTo(now.getValue().minus(Examination.AI_GRADING_STALE_AFTER));
        assertThat(readCutoff.getValue()).isEqualTo(now.getValue().minus(Examination.SOLUTION_READ_STALE_AFTER));
    }

    @Test
    void theGradingAfterASolveWaitsWhileTheExamCannotBeAcquired() {
        when(exams.acquireAiGrading(eq(EXAM), any(), any(), any(), any())).thenReturn(0);
        judgeSays(4, "Full marks.");

        service.startAfterSolve(EXAM, UUID.randomUUID());

        verify(gateway, never()).chat(any());
    }

    @Test
    void aRegradeAfterASolutionReadKeepsTheJudgeOfTheLatestAiGrade() {
        when(grades.findByExamId(EXAM)).thenReturn(List.of(
            aiGrade("qwen4-35b-a3b", 1), aiGrade("gpt-oss-120b", 5), aiGrade(null, 9)));
        assertThat(service.previousJudge(EXAM).id()).isEqualTo("gpt-oss-120b");

        // A grade a person set later does not name a judge and is skipped.
        Grade human = aiGrade("qwen3.8-27b", 10);
        human.setAutoGraded(false);
        when(grades.findByExamId(EXAM)).thenReturn(List.of(aiGrade("gpt-oss-120b", 5), human));
        assertThat(service.previousJudge(EXAM).id()).isEqualTo("gpt-oss-120b");
    }

    @Test
    void aRegradeFallsBackToTheDefaultJudgeForExternalRetiredUnknownOrNoJudge() {
        for (String id : List.of("gpt-5.5", "qwen3.6-35b-a3b", "no-such-model")) {
            when(grades.findByExamId(EXAM)).thenReturn(List.of(aiGrade(id, 1)));
            assertThat(service.previousJudge(EXAM).id()).as(id).isEqualTo(SolverStrategies.DEFAULT_ID);
        }
        when(grades.findByExamId(EXAM)).thenReturn(List.of());
        assertThat(service.previousJudge(EXAM).id()).isEqualTo(SolverStrategies.DEFAULT_ID);
    }

    @Test
    void theGradingAfterASolutionReadUsesThePreviousJudge() {
        Grade earlier = aiGrade("gpt-oss-120b", 1);
        earlier.setAnswer(answer);
        when(grades.findByExamId(EXAM)).thenReturn(List.of(earlier));
        judgeSays(3, "Mostly right.");

        service.startAfterSolutionRead(EXAM, UUID.randomUUID());

        ArgumentCaptor<LlmRequest> sent = ArgumentCaptor.forClass(LlmRequest.class);
        verify(gateway).chat(sent.capture());
        assertThat(sent.getValue().model().id()).isEqualTo("openai/gpt-oss-120b");
    }

    private static Grade aiGrade(String judge, int order) {
        Grade g = new Grade();
        g.setAutoGraded(true);
        g.setGraderModel(judge);
        g.setAnswer(new AIAnswer());
        org.springframework.test.util.ReflectionTestUtils.setField(g, "updatedAt",
            java.time.OffsetDateTime.now().minusMinutes(100 - order));
        return g;
    }

    @Test
    void theRunRenewsItsLeaseBeforeEveryTask() {
        TaskBlock second = new TaskBlock();
        second.setExamId(EXAM);
        second.setType("text");
        second.setPrompt("Name one status code.");
        second.setPoints(BigDecimal.ONE);
        second.setReferenceAnswer("200");
        AIAnswer secondAnswer = new AIAnswer();
        secondAnswer.setTaskId(second.getId());
        secondAnswer.setExamId(EXAM);
        when(tasks.findByExamIdOrderByPositionAsc(EXAM)).thenReturn(List.of(task, second));
        when(answers.findByExamId(EXAM)).thenReturn(List.of(answer, secondAnswer));
        judgeSays(1, "ok");

        service.run(EXAM, RUN, AiGradingService.judge(null), UUID.randomUUID());

        verify(exams, org.mockito.Mockito.times(2)).renewAiGrading(eq(EXAM), eq(RUN), any());
    }

    @Test
    void theGradingAfterASolutionReadRunsInTheReadsJob() {
        UUID readJob = UUID.randomUUID();
        judgeSays(3, "Mostly right.");

        service.startAfterSolutionRead(EXAM, readJob);

        ArgumentCaptor<LlmRequest> sent = ArgumentCaptor.forClass(LlmRequest.class);
        verify(gateway).chat(sent.capture());
        assertThat(sent.getValue().jobId()).isEqualTo(readJob);
        assertThat(sent.getValue().purpose()).isEqualTo("exam-grade");
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());
        verify(exams).releaseAiGrading(eq(EXAM), any());
    }

    @Test
    void aRunThePoolRefusesIsReportedAndReleasesTheExam() {
        AiGradingService refusing = new AiGradingService(tasks, answers, grades, gradeService, gateway, jobs, access,
            mock(SseHub.class), r -> { throw new java.util.concurrent.RejectedExecutionException("full"); }, exams);

        assertThatThrownBy(() -> refusing.start(EXAM, null))
            .isInstanceOf(ApiException.class)
            .extracting(e -> ((ApiException) e).status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verify(exams).releaseAiGrading(eq(EXAM), any());
        verify(gateway, never()).chat(any());
    }

    private void judgeSays(Number score, String rationale) {
        when(gateway.chat(any())).thenReturn(response(Map.of("score", score, "rationale", rationale)));
    }

    private static LlmResponse response(Map<String, Object> args) {
        return new LlmResponse(null, args, "openai/gpt-oss-120b", Provider.LOGOS, null);
    }
}
