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
import de.tum.cit.hestia.assessment.parse.PdfPageCounter;
import de.tum.cit.hestia.assessment.parse.PdfRasterizer;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.sse.SseHub;
import de.tum.cit.hestia.assessment.storage.StorageService;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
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

    private ExaminationRepository exams;
    private TaskBlockRepository tasks;
    private LlmGateway gateway;
    private SolutionParseService service;

    @BeforeEach
    void setUp() {
        exams = mock(ExaminationRepository.class);
        tasks = mock(TaskBlockRepository.class);
        gateway = mock(LlmGateway.class);
        PdfRasterizer rasterizer = mock(PdfRasterizer.class);
        StorageService storage = mock(StorageService.class);
        PdfPageCounter pages = mock(PdfPageCounter.class);
        service = new SolutionParseService(exams, tasks, storage, gateway, mock(LlmJobs.class), mock(Access.class),
            rasterizer, pages, mock(SseHub.class), Runnable::run);

        when(storage.download(eq(SolutionParseService.BUCKET), anyString())).thenReturn(new byte[] {1});
        when(pages.pageCount(any())).thenReturn(2);
        when(rasterizer.rasterize(any(), anyFloat())).thenReturn(List.of(new byte[] {2}, new byte[] {3}));
        when(tasks.findByExamIdOrderByPositionAsc(EXAM)).thenReturn(List.of(task(TASK_A, 1), task(TASK_B, 2)));
        when(tasks.updateReferenceAnswer(any(), eq(EXAM), eq(RUN), anyString())).thenReturn(1);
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
            mock(SseHub.class), r -> { throw new java.util.concurrent.RejectedExecutionException("full"); });
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        when(exams.findById(EXAM)).thenReturn(java.util.Optional.of(exam));
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", "org/exam-solution.pdf");
        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any())).thenReturn(1);

        refusing.startAfterExamParse(EXAM, UUID.randomUUID());

        verify(exams).finishSolutionParsing(eq(EXAM), any(), eq("failed"), eq(SolutionParseService.ERR_UNEXPECTED));
    }

    @Test
    void aReadAlreadyRunningCostsNoJobAndARefusedJobUndoesTheClaim() {
        LlmJobs jobs = mock(LlmJobs.class);
        Access access = mock(Access.class);
        SolutionParseService guarded = new SolutionParseService(exams, tasks, mock(StorageService.class), gateway,
            jobs, access, mock(PdfRasterizer.class), mock(PdfPageCounter.class), mock(SseHub.class), Runnable::run);
        de.tum.cit.hestia.assessment.examination.Examination exam = new de.tum.cit.hestia.assessment.examination.Examination();
        exam.setId(EXAM);
        exam.setStatus("grading");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionFileUrl", "org/exam-solution.pdf");
        org.springframework.test.util.ReflectionTestUtils.setField(exam, "solutionStatus", "done");
        when(access.requireExaminationForWrite(EXAM)).thenReturn(exam);
        when(tasks.countByExamId(EXAM)).thenReturn(2L);

        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any())).thenReturn(0);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> guarded.start(EXAM))
            .isInstanceOf(de.tum.cit.hestia.assessment.error.ApiException.class);
        verify(jobs, never()).admit(anyString(), anyString(), any(), any());

        when(exams.startSolutionParsing(eq(EXAM), any(), any(), any())).thenReturn(1);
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
