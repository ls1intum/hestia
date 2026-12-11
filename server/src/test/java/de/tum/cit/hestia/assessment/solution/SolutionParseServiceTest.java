package de.tum.cit.hestia.assessment.solution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.LlmContent;
import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmJobs;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.Provider;
import de.tum.cit.hestia.assessment.ai.ParserStrategies;
import de.tum.cit.hestia.assessment.ai.ParserStrategy;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.grading.AiGradingService;
import de.tum.cit.hestia.assessment.parse.PdfPageCounter;
import de.tum.cit.hestia.assessment.parse.PdfRasterizer;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.sse.SseHub;
import de.tum.cit.hestia.assessment.storage.StorageService;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.core.OrgContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Reading a model solution: only this exam's tasks get a reference answer; failures are recorded. */
class SolutionParseServiceTest {

    private static final UUID EXAM = UUID.randomUUID();
    private static final UUID TASK_A = UUID.randomUUID();
    private static final UUID TASK_B = UUID.randomUUID();
    private static final UUID RUN = UUID.randomUUID();
    private static final UUID ORG = UUID.randomUUID();

    private ExaminationRepository exams;
    private TaskBlockRepository tasks;
    private LlmGateway gateway;
    private AiGradingService aiGrading;
    private SolutionParseService service;

    @BeforeEach
    void setUp() {
        exams = mock(ExaminationRepository.class);
        tasks = mock(TaskBlockRepository.class);
        gateway = mock(LlmGateway.class);
        aiGrading = mock(AiGradingService.class);
        PdfRasterizer rasterizer = mock(PdfRasterizer.class);
        StorageService storage = mock(StorageService.class);
        PdfPageCounter pages = mock(PdfPageCounter.class);
        service = new SolutionParseService(exams, tasks, storage, gateway, mock(LlmJobs.class), mock(Access.class),
            rasterizer, pages, mock(SseHub.class), Runnable::run, aiGrading);

        when(storage.download(eq(SolutionParseService.BUCKET), anyString())).thenReturn(new byte[] {1});
        when(pages.pageCount(any())).thenReturn(2);
        when(rasterizer.rasterize(any(), anyFloat())).thenReturn(List.of(new byte[] {2}, new byte[] {3}));
        when(tasks.findByExamIdOrderByPositionAsc(EXAM)).thenReturn(List.of(task(TASK_A, 1), task(TASK_B, 2)));
        when(tasks.updateReferenceAnswer(any(), eq(EXAM), eq(RUN), anyString())).thenReturn(1);
        when(exams.renewSolutionParsing(eq(EXAM), eq(RUN), any())).thenReturn(1);
    }

    @Test
    void theReadRenewsItsLeaseWhenItStartsAndBeforeEveryModelCall() {
        when(gateway.chat(any()))
            .thenReturn(answer(List.of(Map.of("task_id", TASK_A.toString(), "reference_answer", "first"))))
            .thenReturn(answer(List.of(Map.of("task_id", TASK_B.toString(), "reference_answer", "second"))));

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        verify(exams, times(3)).renewSolutionParsing(eq(EXAM), eq(RUN), any());
    }

    @Test
    void aReadThatWasTakenOverWhileQueuedCallsNoModel() {
        when(exams.renewSolutionParsing(eq(EXAM), eq(RUN), any())).thenReturn(0);

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        verify(gateway, never()).chat(any());
        verify(tasks, never()).updateReferenceAnswer(any(), any(), any(), any());
    }

    @Test
    void writesReferenceAnswersOnlyForTasksOfThisExam() {
        UUID foreign = UUID.randomUUID();
        when(gateway.chat(any())).thenReturn(answer(List.of(
            Map.of("task_id", TASK_A.toString(), "reference_answer", "final", "grading_notes", "1 point each"),
            Map.of("task_id", foreign.toString(), "reference_answer", "not ours"),
            Map.of("task_id", "not-a-uuid", "reference_answer", "x"),
            Map.of("task_id", TASK_B.toString(), "reference_answer", "  "))));

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        verify(tasks).updateReferenceAnswer(TASK_A, EXAM, RUN, "final\n\nGrading notes: 1 point each");
        verify(tasks, never()).updateReferenceAnswer(eq(foreign), any(), any(), any());
        verify(tasks, never()).updateReferenceAnswer(eq(TASK_B), any(), any(), any());
        verify(exams).finishSolutionParsing(EXAM, RUN, "done", null);
    }

    @Test
    void sendsTheTaskListAndThePageImagesToTheLogosParserWithTheForcedTool() {
        when(gateway.chat(any())).thenReturn(answer(List.of(
            Map.of("task_id", TASK_A.toString(), "reference_answer", "final"),
            Map.of("task_id", TASK_B.toString(), "reference_answer", "also final"))));

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        ArgumentCaptor<LlmRequest> sent = ArgumentCaptor.forClass(LlmRequest.class);
        verify(gateway).chat(sent.capture());
        LlmRequest request = sent.getValue();
        assertThat(request.model().provider()).isEqualTo(Provider.LOGOS);
        assertThat(request.model().external()).isFalse();
        assertThat(request.purpose()).isEqualTo("exam-solution");
        assertThat(request.temperature()).isEqualTo(0.0);
        assertThat(request.tool().name()).isEqualTo("submit_reference_answers");
        List<LlmContent.ContentPart> parts = ((LlmContent.MultipartContent) request.user()).parts();
        assertThat(((LlmContent.TextPart) parts.getFirst()).text()).contains("id=" + TASK_A, "points=2");
        assertThat(parts).filteredOn(p -> p instanceof LlmContent.ImageUrlPart).hasSize(2);
    }

    @Test
    void tasksTheModelSkippedAreAskedForOnceMoreOnTheirOwn() {
        when(gateway.chat(any()))
            .thenReturn(answer(List.of(Map.of("task_id", TASK_A.toString(), "reference_answer", "first"))))
            .thenReturn(answer(List.of(Map.of("task_id", TASK_B.toString(), "reference_answer", "second"))));

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        ArgumentCaptor<LlmRequest> sent = ArgumentCaptor.forClass(LlmRequest.class);
        verify(gateway, times(2)).chat(sent.capture());
        String retryTasks = ((LlmContent.TextPart) ((LlmContent.MultipartContent) sent.getAllValues().get(1).user())
            .parts().getFirst()).text();
        assertThat(retryTasks).contains("id=" + TASK_B).doesNotContain("id=" + TASK_A);
        verify(tasks).updateReferenceAnswer(TASK_A, EXAM, RUN, "first");
        verify(tasks).updateReferenceAnswer(TASK_B, EXAM, RUN, "second");
        verify(exams).finishSolutionParsing(EXAM, RUN, "done", null);
    }

    @Test
    void aFailedSecondPassKeepsTheFirstPassAnswersAndReportsAPartialRead() {
        when(gateway.chat(any()))
            .thenReturn(answer(List.of(Map.of("task_id", TASK_A.toString(), "reference_answer", "first"))))
            .thenThrow(new AiExceptions.ProviderException("upstream said: exam text", 502));

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        verify(tasks).updateReferenceAnswer(TASK_A, EXAM, RUN, "first");
        verify(tasks, never()).updateReferenceAnswer(eq(TASK_B), any(), any(), any());
        verify(exams).finishSolutionParsing(EXAM, RUN, "done", SolutionParseService.partial(1));
        assertThat(SolutionParseService.partial(1)).doesNotContain("exam text");
    }

    @Test
    void aSuccessfulReadStartsTheAiGradingInItsJobOnlyIfItStillOwnsTheExam() {
        UUID job = UUID.randomUUID();
        when(gateway.chat(any())).thenReturn(answer(List.of(
            Map.of("task_id", TASK_A.toString(), "reference_answer", "final"),
            Map.of("task_id", TASK_B.toString(), "reference_answer", "also final"))));

        // Overtaken (a new upload or a later read): no grading against references it did not finish.
        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), job);
        verify(aiGrading, never()).startAfterSolutionRead(any(), any());

        when(exams.finishSolutionParsing(EXAM, RUN, "done", null)).thenReturn(1);
        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), job);
        verify(aiGrading).startAfterSolutionRead(EXAM, job);
    }

    @Test
    void aFailedReadStartsNoAiGrading() {
        when(gateway.chat(any())).thenThrow(new AiExceptions.ProviderException("busy", 503));
        when(exams.finishSolutionParsing(any(), any(), any(), any())).thenReturn(1);

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        verify(aiGrading, never()).startAfterSolutionRead(any(), any());
    }

    @Test
    void theReadAfterAnExamParseTakesOverARunningRead() {
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", "org/exam-solution.pdf");
        when(exams.findById(EXAM)).thenReturn(java.util.Optional.of(exam));
        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any(), any())).thenReturn(1);

        service.startAfterExamParse(EXAM, UUID.randomUUID());

        ArgumentCaptor<java.time.OffsetDateTime> now = ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
        ArgumentCaptor<java.time.OffsetDateTime> cutoff = ArgumentCaptor.forClass(java.time.OffsetDateTime.class);
        verify(exams).startSolutionParsing(eq(EXAM), any(), now.capture(), cutoff.capture(), any());
        assertThat(cutoff.getValue()).isEqualTo(now.getValue());
    }

    @Test
    void aReadThePoolRefusesOnRequestIsUndoneAndReported() {
        LlmJobs jobs = mock(LlmJobs.class);
        Access access = mock(Access.class);
        SolutionParseService refusing = new SolutionParseService(exams, tasks, mock(StorageService.class), gateway,
            jobs, access, mock(PdfRasterizer.class), mock(PdfPageCounter.class), mock(SseHub.class),
            r -> { throw new java.util.concurrent.RejectedExecutionException("full"); }, aiGrading);
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        exam.setStatus("grading");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", "org/exam-solution.pdf");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionStatus", "done");
        when(access.requireExaminationForWrite(EXAM)).thenReturn(exam);
        when(tasks.countByExamId(EXAM)).thenReturn(2L);
        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any(), any())).thenReturn(1);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> refusing.start(EXAM))
            .isInstanceOf(de.tum.cit.hestia.assessment.error.ApiException.class)
            .extracting(e -> ((de.tum.cit.hestia.assessment.error.ApiException) e).status())
            .isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        verify(exams).undoSolutionParsing(eq(EXAM), any(), eq("done"), isNull());
    }

    @Test
    void readingIsRefusedWhileAiGradingHoldsTheExam() {
        LlmJobs jobs = mock(LlmJobs.class);
        Access access = mock(Access.class);
        SolutionParseService guarded = new SolutionParseService(exams, tasks, mock(StorageService.class), gateway,
            jobs, access, mock(PdfRasterizer.class), mock(PdfPageCounter.class), mock(SseHub.class), Runnable::run,
            aiGrading);
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        exam.setStatus("grading");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", "org/exam-solution.pdf");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "aiGradeStartedAt", java.time.OffsetDateTime.now());
        when(access.requireExaminationForWrite(EXAM)).thenReturn(exam);
        when(exams.findById(EXAM)).thenReturn(java.util.Optional.of(exam));
        when(tasks.countByExamId(EXAM)).thenReturn(2L);
        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any(), any())).thenReturn(0);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> guarded.start(EXAM))
            .isInstanceOf(de.tum.cit.hestia.assessment.error.ApiException.class)
            .hasMessageContaining("AI grading");
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());

        // An upload is refused before the file is stored.
        StorageService storage = mock(StorageService.class);
        SolutionParseService uploads = new SolutionParseService(exams, tasks, storage, gateway, jobs, access,
            mock(PdfRasterizer.class), mock(PdfPageCounter.class), mock(SseHub.class), Runnable::run, aiGrading);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> uploads.store(exam, new byte[] {1}))
            .isInstanceOf(de.tum.cit.hestia.assessment.error.ApiException.class);
        verify(storage, never()).store(any(), any(), any());
    }

    @Test
    void anUploadThatLosesTheLockLeavesTheCurrentSolutionUntouched() {
        StorageService storage = mock(StorageService.class);
        SolutionParseService uploads = new SolutionParseService(exams, tasks, storage, gateway, mock(LlmJobs.class),
            mock(Access.class), mock(PdfRasterizer.class), mock(PdfPageCounter.class), mock(SseHub.class),
            Runnable::run, aiGrading);
        de.tum.cit.hestia.assessment.examination.Examination exam = gradingExam("org/old-solution.pdf");
        // An AI grading run takes the lock between the check and the guarded update.
        when(exams.setSolutionFile(eq(EXAM), anyString(), any())).thenReturn(0);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> OrgContext.call(ORG, () -> uploads.store(exam, new byte[] {1})))
            .isInstanceOf(de.tum.cit.hestia.assessment.error.ApiException.class);

        ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
        verify(storage).store(eq(SolutionParseService.BUCKET), stored.capture(), any());
        assertThat(stored.getValue()).isNotEqualTo("org/old-solution.pdf").startsWith(ORG + "/" + EXAM + "-solution-");
        verify(storage).delete(SolutionParseService.BUCKET, stored.getValue());
        verify(storage, never()).delete(SolutionParseService.BUCKET, "org/old-solution.pdf");
    }

    @Test
    void anUploadSwitchesToItsOwnFileAndThenDeletesTheReplacedOne() throws Exception {
        StorageService storage = mock(StorageService.class);
        SolutionParseService uploads = new SolutionParseService(exams, tasks, storage, gateway, mock(LlmJobs.class),
            mock(Access.class), mock(PdfRasterizer.class), mock(PdfPageCounter.class), mock(SseHub.class),
            Runnable::run, aiGrading);
        de.tum.cit.hestia.assessment.examination.Examination exam = gradingExam("org/old-solution.pdf");
        when(exams.setSolutionFile(eq(EXAM), anyString(), any())).thenReturn(1);

        String path = OrgContext.call(ORG, () -> uploads.store(exam, new byte[] {1}));

        verify(exams).setSolutionFile(eq(EXAM), eq(path), any());
        verify(storage).delete(SolutionParseService.BUCKET, "org/old-solution.pdf");
        verify(storage, never()).delete(SolutionParseService.BUCKET, path);

        // A failed write changes no record.
        org.mockito.Mockito.doThrow(new IllegalStateException("disk full")).when(storage).store(any(), any(), any());
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> OrgContext.call(ORG, () -> uploads.store(exam, new byte[] {1})))
            .isInstanceOf(IllegalStateException.class);
        verify(exams, times(1)).setSolutionFile(any(), any(), any());
    }

    private static de.tum.cit.hestia.assessment.examination.Examination gradingExam(String solutionFile) {
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        exam.setStatus("grading");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", solutionFile);
        return exam;
    }

    @Test
    void noMatchingAnswerFailsTheRead() {
        when(gateway.chat(any())).thenReturn(answer(List.of(
            Map.of("task_id", UUID.randomUUID().toString(), "reference_answer", "elsewhere"))));

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        verify(tasks, never()).updateReferenceAnswer(any(), any(), any(), any());
        verify(exams).finishSolutionParsing(EXAM, RUN, "failed", SolutionParseService.ERR_NO_MATCH);
    }

    @Test
    void aModelFailureIsRecordedAndNeverFallsBackToAnotherModel() {
        when(gateway.chat(any())).thenThrow(new AiExceptions.ProviderException("busy", 503));

        service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID());

        verify(gateway).chat(any());
        verify(exams).finishSolutionParsing(EXAM, RUN, "failed", SolutionParseService.ERR_AI);
        verify(exams, never()).finishSolutionParsing(any(), any(), eq("done"), isNull());
    }

    @Test
    void anErrorStillRecordsTheOutcomeSoTheExamDoesNotReadForever() {
        when(gateway.chat(any())).thenThrow(new OutOfMemoryError("test"));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> service.run(EXAM, RUN, "org/exam-solution.pdf", logosParser(), UUID.randomUUID()))
            .isInstanceOf(OutOfMemoryError.class);

        verify(exams).finishSolutionParsing(EXAM, RUN, "failed", SolutionParseService.ERR_UNEXPECTED);
    }

    @Test
    void aReadThePoolRefusesReleasesItsClaim() {
        SolutionParseService refusing = new SolutionParseService(exams, tasks, mock(StorageService.class), gateway,
            mock(LlmJobs.class), mock(Access.class), mock(PdfRasterizer.class), mock(PdfPageCounter.class),
            mock(SseHub.class), r -> { throw new java.util.concurrent.RejectedExecutionException("full"); }, aiGrading);
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        when(exams.findById(EXAM)).thenReturn(java.util.Optional.of(exam));
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", "org/exam-solution.pdf");
        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any(), any())).thenReturn(1);

        refusing.startAfterExamParse(EXAM, UUID.randomUUID());

        verify(exams).finishSolutionParsing(eq(EXAM), any(), eq("failed"), eq(SolutionParseService.ERR_BUSY));
    }

    @Test
    void aReadAlreadyRunningCostsNoJobAndARefusedJobUndoesTheClaim() {
        LlmJobs jobs = mock(LlmJobs.class);
        Access access = mock(Access.class);
        SolutionParseService guarded = new SolutionParseService(exams, tasks, mock(StorageService.class), gateway,
            jobs, access, mock(PdfRasterizer.class), mock(PdfPageCounter.class), mock(SseHub.class), Runnable::run,
            aiGrading);
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        exam.setStatus("grading");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", "org/exam-solution.pdf");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionStatus", "done");
        when(access.requireExaminationForWrite(EXAM)).thenReturn(exam);
        when(tasks.countByExamId(EXAM)).thenReturn(2L);

        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any(), any())).thenReturn(0);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> guarded.start(EXAM))
            .isInstanceOf(de.tum.cit.hestia.assessment.error.ApiException.class);
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());

        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any(), any())).thenReturn(1);
        when(jobs.admit(anyString(), anyString(), any(), any())).thenThrow(new IllegalStateException("limit"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> guarded.start(EXAM))
            .isInstanceOf(IllegalStateException.class);
        verify(exams).undoSolutionParsing(eq(EXAM), any(), eq("done"), isNull());
    }

    @Test
    void referenceAnswersIgnoreUnknownIdsAndMalformedEntries() {
        Map<UUID, String> answers = SolutionPrompts.referenceAnswers(Map.of("answers", List.of(
            Map.of("task_id", TASK_A.toString(), "reference_answer", " 42 "),
            Map.of("task_id", UUID.randomUUID().toString(), "reference_answer", "foreign"),
            "not an object",
            Map.of("reference_answer", "no id"))), Set.of(TASK_A, TASK_B));

        assertThat(answers).containsExactly(Map.entry(TASK_A, "42"));
        assertThat(SolutionPrompts.referenceAnswers(Map.of(), Set.of(TASK_A))).isEmpty();
        assertThat(SolutionPrompts.referenceAnswers(null, Set.of(TASK_A))).isEmpty();
    }

    private static ParserStrategy logosParser() {
        return ParserStrategies.resolve(ParserStrategies.DEFAULT_ID);
    }

    private static LlmResponse answer(List<?> answers) {
        return new LlmResponse(null, Map.of("answers", answers), "Qwen/Qwen3.8-27B", Provider.LOGOS, null);
    }

    private static TaskBlock task(UUID id, int position) {
        TaskBlock t = new TaskBlock();
        t.setId(id);
        t.setExamId(EXAM);
        t.setPosition(position);
        t.setType("text");
        t.setPrompt("Question " + position);
        t.setPoints(BigDecimal.valueOf(2));
        return t;
    }
}
