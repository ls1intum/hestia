package de.tum.cit.hestia.assessment.solve;

import de.tum.cit.hestia.ai.LlmContent;
import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.ModelRef;
import de.tum.cit.hestia.ai.Provider;
import de.tum.cit.hestia.assessment.ai.SolverStrategies;
import de.tum.cit.hestia.assessment.prompts.Prompts;
import de.tum.cit.hestia.assessment.section.Section;
import de.tum.cit.hestia.assessment.section.SectionBlock;
import de.tum.cit.hestia.assessment.section.SectionBlockRepository;
import de.tum.cit.hestia.assessment.section.SectionFigure;
import de.tum.cit.hestia.assessment.section.SectionFigureRepository;
import de.tum.cit.hestia.assessment.section.SectionRepository;
import de.tum.cit.hestia.assessment.sse.SseHub;
import de.tum.cit.hestia.assessment.storage.StorageService;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Until now the solver could not see figures at all: it received the literal
 * token "[Figure 2.1]" and nothing else, so an uploaded image was stored,
 * displayed, and then ignored by the model answering the question about it.
 *
 * <p>These tests pin the two halves of the fix — images do reach the request, and
 * they are withheld from a model that cannot accept them, since the solver model
 * is pinned at exam creation and old exams may be bound to a text-only one.
 */
class SolveFiguresTest {

    private static final UUID EXAM = UUID.randomUUID();
    private static final UUID SECTION = UUID.randomUUID();

    private SectionRepository sectionRepository;
    private SectionBlockRepository blockRepository;
    private SectionFigureRepository figureRepository;
    private StorageService storage;
    private SolveCore core;
    private LlmGateway gateway;

    @BeforeEach
    void setUp() {
        sectionRepository = mock(SectionRepository.class);
        blockRepository = mock(SectionBlockRepository.class);
        figureRepository = mock(SectionFigureRepository.class);
        storage = mock(StorageService.class);
        gateway = mock(LlmGateway.class);
        core = new SolveCore(
            sectionRepository, blockRepository, figureRepository, storage,
            mock(AIAnswerRepository.class), mock(TaskBlockRepository.class),
            mock(PlatformTransactionManager.class), mock(SseHub.class), gateway);

        Section section = new Section();
        section.setExamId(EXAM);
        section.setPosition(2);
        section.setName("Teil B");
        when(sectionRepository.findByIdAndExamId(SECTION, EXAM)).thenReturn(Optional.of(section));
    }

    private SectionBlock block(String kind, int position, String content) {
        SectionBlock b = new SectionBlock();
        b.setExamId(EXAM);
        b.setSectionId(SECTION);
        b.setKind(kind);
        b.setPosition(position);
        b.setContent(content);
        return b;
    }

    private void withFigureImage(SectionBlock block, String path, byte[] bytes) {
        withFigureImage(block, path, bytes, null);
    }

    private void withFigureImage(SectionBlock block, String path, byte[] bytes, String caption) {
        SectionFigure fig = new SectionFigure();
        fig.setBlockId(block.getId());
        fig.setStoragePath(path);
        fig.setSource("pdf");
        fig.setCaption(caption);
        when(figureRepository.findByBlockIdOrderByPositionAsc(block.getId()))
            .thenReturn(List.of(fig));
        when(storage.download("exam-figures", path)).thenReturn(bytes);
    }

    /** The prompt body, whether or not images were attached alongside it. */
    private static String promptTextOf(LlmRequest request) {
        if (request.user() instanceof LlmContent.TextContent t) return t.text();
        LlmContent.ContentPart first =
            ((LlmContent.MultipartContent) request.user()).parts().get(0);
        return ((LlmContent.TextPart) first).text();
    }

    /** Captures the request a solve would send for this context. */
    private LlmRequest requestFor(SolveCore.PromptContext ctx) {
        when(gateway.chat(any())).thenReturn(new LlmResponse(
            null, Map.of("answers", List.of()), "m", Provider.OPENAI, null));
        core.askForAnswers(new SolveCore.ModelCall(ModelRef.of(Provider.OPENAI, "m"), null, null),
            "sys", ctx, List.of(), null);
        ArgumentCaptor<LlmRequest> req = ArgumentCaptor.forClass(LlmRequest.class);
        verify(gateway).chat(req.capture());
        return req.getValue();
    }

    @Test
    void attachesFigureImagesLabelledToMatchTheirPlaceholder() {
        SectionBlock fig = block("figure", 1, "Abbildung 3 — Zustandsdiagramm");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        withFigureImage(fig, "u/e/auto/x.png", new byte[]{1, 2, 3, 4});

        LlmRequest request = requestFor(core.loadContext(EXAM, SECTION, true));

        assertThat(request.user()).isInstanceOf(LlmContent.MultipartContent.class);
        List<LlmContent.ContentPart> parts =
            ((LlmContent.MultipartContent) request.user()).parts();
        assertThat(parts).hasSize(3);
        // Section position is 2, first figure -> "Figure 2.1", the same string the
        // prompt body uses for the placeholder.
        assertThat(parts.get(1)).isEqualTo(new LlmContent.TextPart("Figure 2.1:"));
        assertThat(parts.get(2)).isInstanceOf(LlmContent.ImageUrlPart.class);
        assertThat(((LlmContent.ImageUrlPart) parts.get(2)).url())
            .startsWith("data:image/png;base64,");
        assertThat(((LlmContent.TextPart) parts.get(0)).text()).contains("[Figure 2.1]");
    }

    @Test
    void sendsTextOnlyToASolverModelThatCannotSeeImages() {
        SectionBlock fig = block("figure", 1, "Abbildung 3");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        withFigureImage(fig, "u/e/auto/x.png", new byte[]{1, 2, 3});

        // gemma-4-31b-it is a retired, text-only model an old exam may still be pinned to.
        boolean vision = SolverStrategies.resolve("gemma-4-31b-it").supportsVision();
        LlmRequest request = requestFor(core.loadContext(EXAM, SECTION, vision));

        assertThat(vision).isFalse();
        assertThat(request.user()).isInstanceOf(LlmContent.TextContent.class);
        verify(storage, never()).download(anyString(), anyString());
    }

    /** gpt-oss-120b is the one deliberately text-only solver (it gets figure captions only); a new one must be a conscious choice. */
    @Test
    void everyActiveSolverModelCanAcceptImagesExceptTheTextOnlyLogosDefault() {
        assertThat(SolverStrategies.all())
            .filteredOn(s -> !s.id().equals("gpt-oss-120b"))
            .allSatisfy(s -> assertThat(s.supportsVision())
                .as("active solver %s", s.id()).isTrue());
        assertThat(SolverStrategies.resolve("gpt-oss-120b").supportsVision()).isFalse();
    }

    @Test
    void stillSendsTextWhenAFigureBlockHasNoImageYet() {
        SectionBlock fig = block("figure", 1, "Abbildung 3 — Zustandsdiagramm");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        when(figureRepository.findByBlockIdOrderByPositionAsc(fig.getId())).thenReturn(List.of());

        LlmRequest request = requestFor(core.loadContext(EXAM, SECTION, true));

        assertThat(request.user()).isInstanceOf(LlmContent.TextContent.class);
    }

    @Test
    void carriesTheFigureCaptionIntoThePromptText() {
        // The caption used to be dropped, leaving the model a bare token even when
        // the parser had extracted a perfectly good description.
        String prompt = Prompts.buildSectionUserPrompt(
            new Prompts.SectionPromptInfo(SECTION.toString(), 2, "Teil B"),
            List.of(new Prompts.BlockPromptInfo(
                UUID.randomUUID().toString(), SECTION.toString(), 1, "figure",
                "Abbildung 3 — Zustandsdiagramm des Automaten")),
            List.of());

        assertThat(prompt).contains("[Figure 2.1] Abbildung 3 — Zustandsdiagramm des Automaten");
    }

    @Test
    void prefersTheFiguresOwnCaptionOverTheBlocksParseRecord() {
        SectionBlock fig = block("figure", 1, "Abbildung 3 — wie der Parser sie las");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        withFigureImage(fig, "u/e/auto/x.png", new byte[]{1, 2, 3}, "Vom Autor korrigierte Bildunterschrift");

        LlmRequest request = requestFor(core.loadContext(EXAM, SECTION, true));

        assertThat(promptTextOf(request))
            .contains("[Figure 2.1] Vom Autor korrigierte Bildunterschrift")
            .doesNotContain("wie der Parser sie las");
    }

    /** A caption is the only figure description a text-only model can ever get. */
    @Test
    void sendsTheCaptionEvenToASolverModelThatCannotSeeImages() {
        SectionBlock fig = block("figure", 1, "Abbildung 3");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        withFigureImage(fig, "u/e/auto/x.png", new byte[]{1, 2, 3}, "Zustandsdiagramm des Automaten");

        LlmRequest request = requestFor(core.loadContext(EXAM, SECTION, false));

        assertThat(request.user()).isInstanceOf(LlmContent.TextContent.class);
        assertThat(promptTextOf(request)).contains("[Figure 2.1] Zustandsdiagramm des Automaten");
    }

    @Test
    void fallsBackToTheBlocksParseRecordWhenTheFigureHasNoCaption() {
        SectionBlock fig = block("figure", 1, "Abbildung 3 — Zustandsdiagramm");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        withFigureImage(fig, "u/e/auto/x.png", new byte[]{1, 2, 3}, null);

        LlmRequest request = requestFor(core.loadContext(EXAM, SECTION, true));

        assertThat(promptTextOf(request)).contains("[Figure 2.1] Abbildung 3 — Zustandsdiagramm");
    }

    @Test
    void skipsAFigureWhoseBytesAreMissingFromStorage() {
        SectionBlock fig = block("figure", 1, "Abbildung 3");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        withFigureImage(fig, "u/e/auto/gone.png", null);

        LlmRequest request = requestFor(core.loadContext(EXAM, SECTION, true));

        assertThat(request.user()).isInstanceOf(LlmContent.TextContent.class);
    }

    @Test
    void numbersFiguresByBlockPositionEvenWhenAnEarlierOneHasNoImage() {
        SectionBlock first = block("figure", 1, "Abbildung 1");
        SectionBlock second = block("figure", 2, "Abbildung 2");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION))
            .thenReturn(List.of(first, second));
        when(figureRepository.findByBlockIdOrderByPositionAsc(first.getId())).thenReturn(List.of());
        withFigureImage(second, "u/e/auto/b.png", new byte[]{9, 9});

        SolveCore.PromptContext ctx = core.loadContext(EXAM, SECTION, true);

        // The image belongs to the SECOND figure block, so it must be labelled 2.2 —
        // labelling it 2.1 would point the model at the wrong placeholder.
        assertThat(ctx.figures()).hasSize(1);
        assertThat(ctx.figures().get(0).label()).isEqualTo("Figure 2.2");
    }

    @Test
    void capsHowManyImagesOneSectionMayAttach() {
        List<SectionBlock> blocks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            SectionBlock b = block("figure", i + 1, "Abbildung " + (i + 1));
            blocks.add(b);
            withFigureImage(b, "u/e/auto/" + i + ".png", new byte[]{1, 2, 3});
        }
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(blocks);

        SolveCore.PromptContext ctx = core.loadContext(EXAM, SECTION, true);

        assertThat(ctx.figures()).hasSize(8);
    }

    @Test
    void derivesTheMimeTypeFromTheStoredExtension() {
        SectionBlock fig = block("figure", 1, "Abbildung 1");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(fig));
        withFigureImage(fig, "u/e/manual.jpg", new byte[]{1, 2, 3});

        SolveCore.PromptContext ctx = core.loadContext(EXAM, SECTION, true);

        assertThat(ctx.figures().get(0).mimeType()).isEqualTo("image/jpeg");
    }

    @Test
    void readsNoFiguresForTheUnassignedBucket() {
        SolveCore.PromptContext ctx = core.loadContext(EXAM, null, true);

        assertThat(ctx.figures()).isEmpty();
        verify(storage, never()).download(anyString(), anyString());
    }

    @Test
    void ignoresContextBlocksWhenCollectingImages() {
        SectionBlock ctxBlock = block("context", 1, "Lesen Sie den folgenden Text.");
        when(blockRepository.findBySectionIdOrderByPositionAsc(SECTION)).thenReturn(List.of(ctxBlock));

        SolveCore.PromptContext ctx = core.loadContext(EXAM, SECTION, true);

        assertThat(ctx.figures()).isEmpty();
        verify(figureRepository, never()).findByBlockIdOrderByPositionAsc(eq(ctxBlock.getId()));
    }
}
