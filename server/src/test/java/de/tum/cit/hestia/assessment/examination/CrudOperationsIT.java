package de.tum.cit.hestia.assessment.examination;

import de.tum.cit.hestia.assessment.AbstractIntegrationTest;
import de.tum.cit.hestia.assessment.section.Section;
import de.tum.cit.hestia.assessment.section.SectionBlock;
import de.tum.cit.hestia.assessment.section.SectionFigure;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.section.SectionBlockRepository;
import de.tum.cit.hestia.assessment.section.SectionFigureRepository;
import de.tum.cit.hestia.assessment.section.SectionRepository;
import de.tum.cit.hestia.assessment.section.FigureCleanupService;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.assessment.storage.StorageService;
import de.tum.cit.hestia.core.AlignmentApi;
import de.tum.cit.hestia.core.AlignmentLinkInfo;
import de.tum.cit.hestia.core.DomainModule;
import de.tum.cit.hestia.core.GoalInfo;
import de.tum.cit.hestia.core.GoalOrigin;
import de.tum.cit.hestia.core.LearningGoalApi;
import de.tum.cit.hestia.core.NewGoal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ExaminationService and SectionService own the multi-step operations that must stay
 * atomic and correct: deep exam duplication and section unconfirm (which also
 * clears AI answers and detaches learning goals). Run against a real DB since
 * they touch several tables.
 */
@AutoConfigureMockMvc // shares the server start with the MockMvc tests
class CrudOperationsIT extends AbstractIntegrationTest {

    private static final String FIGURE_BUCKET = "exam-figures";

    @Autowired ExaminationService examService;
    @Autowired de.tum.cit.hestia.assessment.section.SectionService sectionService;
    @Autowired ExaminationRepository exams;
    @Autowired SectionRepository sections;
    @Autowired TaskBlockRepository tasks;
    @Autowired SectionBlockRepository blocks;
    @Autowired SectionFigureRepository figures;
    @Autowired AIAnswerRepository answers;
    @Autowired StorageService storage;
    @Autowired FigureCleanupService figureCleanup;
    @Autowired PlatformTransactionManager txManager;
    @Autowired LearningGoalApi goalApi;
    @Autowired de.tum.cit.hestia.assessment.lgh.TaskBlockGoalGenerationService goalGeneration;
    @Autowired AlignmentApi alignment;

    private GoalInfo newGoal(String text, GoalOrigin origin, DomainModule createdVia) {
        return runAs("alice", () -> goalApi.create(courseOf("alice"), NewGoal.of(text, origin, createdVia)));
    }

    private void linkToTask(GoalInfo goal, TaskBlock task) {
        runAs("alice", () -> alignment.link(goal.id(), DomainModule.ASSESSMENT, "TASK", task.getId().toString()));
    }

    private List<AlignmentLinkInfo> linksOf(TaskBlock task) {
        return runAs("alice", () -> alignment.goalsFor(DomainModule.ASSESSMENT, "TASK", task.getId().toString()));
    }

    private Examination seedExaminationWithContent() {
        Examination exam = new Examination();
        exam.setCreatedBy(userId("alice"));
        exam.setCourseId(courseOf("alice"));
        exam.setSource("manual");
        exam.setTitle("Original");
        exam.setStatus("ready");
        exam.setSolverModel("openai:gpt-5.5");
        exams.save(exam);

        Section section = new Section();
        section.setExamId(exam.getId());
        section.setName("Part A");
        section.setPosition(0);
        sections.save(section);

        SectionBlock block = new SectionBlock();
        block.setExamId(exam.getId());
        block.setSectionId(section.getId());
        block.setContent("intro context");
        block.setPosition(0);
        blocks.save(block);

        TaskBlock task = new TaskBlock();
        task.setExamId(exam.getId());
        task.setSectionId(section.getId());
        task.setType("text");
        task.setPrompt("Explain X");
        task.setPosition(1);
        tasks.save(task);

        return exam;
    }

    /** Add a figure block with one figure to a section; stores image bytes when provided. */
    private SectionFigure addFigure(Examination exam, Section section, byte[] bytes) {
        SectionBlock figBlock = new SectionBlock();
        figBlock.setExamId(exam.getId());
        figBlock.setSectionId(section.getId());
        figBlock.setKind("figure");
        figBlock.setContent("");
        figBlock.setPosition(2);
        blocks.save(figBlock);

        SectionFigure fig = new SectionFigure();
        fig.setBlockId(figBlock.getId());
        fig.setPosition(0);
        fig.setSource("upload");
        fig.setCaption("Diagram 1");
        String path = orgId() + "/" + exam.getId() + "/" + fig.getId() + ".png";
        fig.setStoragePath(path);
        figures.save(fig);
        if (bytes != null) storage.store(FIGURE_BUCKET, path, bytes);
        return fig;
    }

    @Test
    void duplicateExaminationDeepCopiesContentAsAFreshDraft() {
        Examination src = seedExaminationWithContent();
        Section srcSection = sections.findByExamIdOrderByPositionAsc(src.getId()).get(0);
        byte[] imageBytes = "fake-png-bytes".getBytes(StandardCharsets.UTF_8);
        SectionFigure srcFig = addFigure(src, srcSection, imageBytes);

        TaskBlock srcTask = tasks.findByExamIdOrderByPositionAsc(src.getId()).get(0);
        linkToTask(newGoal("a goal of the source", GoalOrigin.EXAM, DomainModule.ASSESSMENT), srcTask);

        Examination copy = examService.duplicateExamination(src, userId("alice"), null, null);

        assertThat(copy.getId()).isNotEqualTo(src.getId());
        assertThat(copy.getTitle()).isEqualTo("Original (Copy)");
        assertThat(copy.getStatus()).isEqualTo("draft");
        assertThat(copy.getCreatedBy()).isEqualTo(userId("alice"));
        // Solver model carries over so the copy solves with the same model.
        assertThat(copy.getSolverModel()).isEqualTo("openai:gpt-5.5");

        assertThat(sections.findByExamIdOrderByPositionAsc(copy.getId())).hasSize(1);
        List<SectionBlock> copiedBlocks = blocks.findByExamIdOrderByPositionAsc(copy.getId());
        assertThat(copiedBlocks).hasSize(2); // context + figure block
        List<TaskBlock> copiedTaskBlocks = tasks.findByExamIdOrderByPositionAsc(copy.getId());
        assertThat(copiedTaskBlocks).hasSize(1);
        // The copy gets its goals when its sections are confirmed: no links are copied.
        assertThat(linksOf(copiedTaskBlocks.get(0))).isEmpty();
        assertThat(linksOf(srcTask)).hasSize(1);

        // The figure and its image are deep-copied onto the copy's figure block.
        SectionBlock copiedFigBlock = copiedBlocks.stream()
            .filter(b -> "figure".equals(b.getKind())).findFirst().orElseThrow();
        List<SectionFigure> copiedFigures =
            figures.findByBlockIdOrderByPositionAsc(copiedFigBlock.getId());
        assertThat(copiedFigures).hasSize(1);
        SectionFigure copiedFig = copiedFigures.get(0);
        assertThat(copiedFig.getId()).isNotEqualTo(srcFig.getId());
        assertThat(copiedFig.getCaption()).isEqualTo("Diagram 1");
        assertThat(copiedFig.getStoragePath())
            .contains(copy.getId().toString())
            .isNotEqualTo(srcFig.getStoragePath());
        // The bytes were copied to the new path, and the source object is untouched.
        assertThat(storage.download(FIGURE_BUCKET, copiedFig.getStoragePath())).isEqualTo(imageBytes);
        assertThat(storage.download(FIGURE_BUCKET, srcFig.getStoragePath())).isEqualTo(imageBytes);
    }

    @Test
    void duplicateExaminationAppliesTitleAndSolverOverrides() {
        Examination src = seedExaminationWithContent();

        Examination copy = examService.duplicateExamination(
            src, userId("alice"), "  Retry on Claude  ", "anthropic:claude-sonnet-5");

        assertThat(copy.getTitle()).isEqualTo("Retry on Claude"); // trimmed, no " (Copy)" suffix
        assertThat(copy.getSolverModel()).isEqualTo("anthropic:claude-sonnet-5");
    }

    @Test
    void duplicateExaminationSkipsFiguresWhoseSourceBytesAreMissing() {
        Examination src = seedExaminationWithContent();
        Section srcSection = sections.findByExamIdOrderByPositionAsc(src.getId()).get(0);
        // Figure row exists but its image object was never stored.
        addFigure(src, srcSection, null);

        TaskBlock srcTask = tasks.findByExamIdOrderByPositionAsc(src.getId()).get(0);
        linkToTask(newGoal("a goal of the source", GoalOrigin.EXAM, DomainModule.ASSESSMENT), srcTask);

        Examination copy = examService.duplicateExamination(src, userId("alice"), null, null);

        // The figure block is still copied...
        SectionBlock copiedFigBlock = blocks.findByExamIdOrderByPositionAsc(copy.getId()).stream()
            .filter(b -> "figure".equals(b.getKind())).findFirst().orElseThrow();
        // ...but no dangling figure row is persisted for the missing image.
        assertThat(figures.findByBlockIdOrderByPositionAsc(copiedFigBlock.getId())).isEmpty();
    }

    @Test
    void unconfirmSectionClearsConfirmationDropsAnswersAndDetachesGoals() {
        Examination exam = seedExaminationWithContent();
        Section section = sections.findByExamIdOrderByPositionAsc(exam.getId()).get(0);
        section.setConfirmedAt(OffsetDateTime.now());
        sections.save(section);

        TaskBlock task = tasks.findByExamIdOrderByPositionAsc(exam.getId()).get(0);
        AIAnswer answer = new AIAnswer();
        answer.setTaskId(task.getId());
        answer.setExamId(exam.getId());
        answer.setProvider("openai");
        answer.setModel("gpt-5.5");
        answers.save(answer);

        GoalInfo derived = newGoal("derived for the task", GoalOrigin.EXAM, DomainModule.ASSESSMENT);
        GoalInfo written = newGoal("written by a person", GoalOrigin.MANUAL, DomainModule.TEACHING);
        linkToTask(derived, task);
        linkToTask(written, task);

        // The goals to remove are reported by detachGoals (the removal itself runs in the background
        // with the caller's login and is covered by TaskBlockGoalGenerationServiceTest).
        List<UUID> toRemove = runAs("alice", () -> goalGeneration.detachGoals(List.of(task.getId())));
        assertThat(toRemove).containsExactly(derived.id());
        assertThat(linksOf(task)).isEmpty();

        linkToTask(derived, task);
        runAs("alice", () -> sectionService.unconfirmSection(section));

        Section reloaded = sections.findById(section.getId()).orElseThrow();
        assertThat(reloaded.getConfirmedAt()).isNull();
        assertThat(answers.findByTaskId(task.getId())).isEmpty();
        assertThat(linksOf(task)).isEmpty();
        assertThat(runAs("alice", () -> goalApi.goal(written.id()).removed())).isFalse();
    }

    @Test
    void deletingABlockRemovesItsFigureObjectAfterCommit() {
        Examination exam = seedExaminationWithContent();
        Section section = sections.findByExamIdOrderByPositionAsc(exam.getId()).get(0);
        SectionFigure figure = addFigure(exam, section, "block-image".getBytes(StandardCharsets.UTF_8));
        String path = figure.getStoragePath();

        sectionService.deleteBlock(blocks.findById(figure.getBlockId()).orElseThrow());

        assertThat(figures.findById(figure.getId())).isEmpty();
        assertThat(storage.download(FIGURE_BUCKET, path)).isNull();
    }

    @Test
    void deletingAllBlocksInASectionRemovesTheirFigureObjects() {
        Examination exam = seedExaminationWithContent();
        Section section = sections.findByExamIdOrderByPositionAsc(exam.getId()).get(0);
        SectionFigure figure = addFigure(exam, section, "bulk-image".getBytes(StandardCharsets.UTF_8));
        String path = figure.getStoragePath();

        sectionService.deleteBlocks(exam.getId(), section.getId());

        assertThat(blocks.findBySectionIdOrderByPositionAsc(section.getId())).isEmpty();
        assertThat(storage.download(FIGURE_BUCKET, path)).isNull();
    }

    @Test
    void deletingASectionRemovesItsFigureObjects() {
        Examination exam = seedExaminationWithContent();
        Section section = sections.findByExamIdOrderByPositionAsc(exam.getId()).get(0);
        SectionFigure figure = addFigure(exam, section, "section-image".getBytes(StandardCharsets.UTF_8));
        String path = figure.getStoragePath();

        runAs("alice", () -> sectionService.deleteSection(section));

        assertThat(sections.findById(section.getId())).isEmpty();
        assertThat(storage.download(FIGURE_BUCKET, path)).isNull();
    }

    @Test
    void deletingAFigureRemovesItsObjectAfterCommit() {
        Examination exam = seedExaminationWithContent();
        Section section = sections.findByExamIdOrderByPositionAsc(exam.getId()).get(0);
        SectionFigure figure = addFigure(exam, section, "figure-image".getBytes(StandardCharsets.UTF_8));
        String path = figure.getStoragePath();

        figureCleanup.deleteFigure(figure);

        assertThat(figures.findById(figure.getId())).isEmpty();
        assertThat(storage.download(FIGURE_BUCKET, path)).isNull();
    }

    @Test
    void rollbackPreservesFigureRowAndObject() {
        Examination exam = seedExaminationWithContent();
        Section section = sections.findByExamIdOrderByPositionAsc(exam.getId()).get(0);
        SectionFigure figure = addFigure(exam, section, "rollback-image".getBytes(StandardCharsets.UTF_8));
        SectionBlock block = blocks.findById(figure.getBlockId()).orElseThrow();

        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            sectionService.deleteBlock(block);
            status.setRollbackOnly();
        });

        assertThat(blocks.findById(block.getId())).isPresent();
        assertThat(figures.findById(figure.getId())).isPresent();
        assertThat(storage.download(FIGURE_BUCKET, figure.getStoragePath())).isNotNull();
    }
}
