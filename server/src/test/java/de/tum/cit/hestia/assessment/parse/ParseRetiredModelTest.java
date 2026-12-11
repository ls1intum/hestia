package de.tum.cit.hestia.assessment.parse;

import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmJobs;
import de.tum.cit.hestia.assessment.error.ApiException;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.storage.StorageService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Re-parsing an exam that was originally parsed by a now-withdrawn model. Only
 * this path can name one — new exams pick from the live catalog — and it must be
 * refused up front rather than rasterizing a PDF for a call that cannot be made.
 */
class ParseRetiredModelTest {

    private static final UUID EXAM_ID = UUID.fromString("00000000-0000-0000-0000-000000000009");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    private final ExaminationRepository examRepository = mock(ExaminationRepository.class);
    private final ParseProgress progress = mock(ParseProgress.class);
    private final ParseInputBuilder inputBuilder = mock(ParseInputBuilder.class);
    private final Access access = mock(Access.class);
    private final LlmJobs jobs = mock(LlmJobs.class);

    private ParseExaminationService service() {
        return new ParseExaminationService(
            examRepository, mock(StorageService.class), mock(LlmGateway.class),
            mock(PdfPageCounter.class), inputBuilder, mock(ParsedExaminationPersister.class),
            mock(ParseMetricsRecorder.class), progress,
            mock(de.tum.cit.hestia.assessment.parse.figures.FigureExtractionService.class), jobs,
            access, mock(de.tum.cit.hestia.assessment.solution.SolutionParseService.class),
            new de.tum.cit.hestia.assessment.storage.UploadLimit(org.springframework.util.unit.DataSize.ofMegabytes(50), org.springframework.util.unit.DataSize.ofMegabytes(100)));
    }

    private void withExamination() {
        Examination exam = new Examination();
        exam.setId(EXAM_ID);
        exam.setCreatedBy(OWNER);
        when(access.requireExaminationForWrite(EXAM_ID)).thenReturn(exam);
    }

    @Test
    void preflightRefusesARetiredParserModel() {
        withExamination();

        assertThatThrownBy(() ->
            service().preflight(EXAM_ID.toString(), "qwen3.6-35b-a3b"))
            .isInstanceOf(ApiException.class)
            .hasMessage(ParseErrorMessages.AI_MODEL_RETIRED)
            .extracting(e -> ((ApiException) e).status())
            .isEqualTo(HttpStatus.GONE);

        // Nothing was started: no status flip, no rasterize, no work queued.
        verify(jobs, never()).admit(any(), any(), any(), any());
        verify(examRepository, never()).save(any());
        verify(inputBuilder, never()).build(any(), any(), any());
        verify(progress, never()).notifyExamination(any());
    }

    @Test
    void preflightStillAcceptsACurrentModel() {
        withExamination();

        assertThat(service().preflight(EXAM_ID.toString(), "gemini-3.5-flash").strategy().id())
            .isEqualTo("gemini-3.5-flash");
        verify(progress).notifyExamination(EXAM_ID);
    }

    @Test
    void anUnknownIdStillFallsBackToTheDefaultRatherThanFailing() {
        withExamination();

        // Unknown ≠ retired: a typo or a client from a newer build should not
        // block a parse, and the registry's default already covers it.
        assertThat(service().preflight(EXAM_ID.toString(), "not-a-model").strategy().id())
            .isEqualTo(de.tum.cit.hestia.assessment.ai.ParserStrategies.DEFAULT_ID);
        verify(progress, never()).fail(any(), anyString());
    }
}
