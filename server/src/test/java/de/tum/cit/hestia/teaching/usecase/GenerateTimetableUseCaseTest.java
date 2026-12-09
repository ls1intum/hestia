package de.tum.cit.hestia.teaching.usecase;

import de.tum.cit.hestia.teaching.dto.ActivityBlockDto;
import de.tum.cit.hestia.teaching.dto.ActivitySectionDto;
import de.tum.cit.hestia.teaching.dto.LearningGoalPlanDto;
import de.tum.cit.hestia.teaching.dto.SessionSkeletonDto;
import de.tum.cit.hestia.teaching.dto.SkeletonBlockDto;
import de.tum.cit.hestia.teaching.dto.SkeletonSectionDto;
import de.tum.cit.hestia.teaching.dto.SubSkillDto;
import de.tum.cit.hestia.teaching.dto.WorkshopInputDto;
import de.tum.cit.hestia.teaching.service.LlmService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GenerateTimetableUseCaseTest {

    @Test
    void parseMaterialsSplitsLinesAndDropsBlanks() {
        assertThat(GenerateTimetableUseCase.parseMaterials("Projector / Screen\n\n  Whiteboard / Blackboard \n"))
                .containsExactly("Projector / Screen", "Whiteboard / Blackboard");
        assertThat(GenerateTimetableUseCase.parseMaterials("  ")).isEmpty();
        assertThat(GenerateTimetableUseCase.parseMaterials(null)).isEmpty();
    }

    @Test
    void restrictToSelectionsKeepsOnlyUserChoices() {
        var section = new ActivitySectionDto("Participants Practice", 10, List.of("10 min - Poll"),
                List.of("quiz / polls", "Think-Pair-Share"), List.of("Sticky Notes & Markers", "Projector / Screen"));
        var block = new ActivityBlockDto("b1", "LEARNING_CYCLE", "Intro", "LG1", "obj", "desc",
                List.of("Group Discussion", "Quiz / Polls"), List.of("Laptops / Computers"), List.of(section), 10);

        var result = GenerateTimetableUseCase.restrictToSelections(block,
                List.of("Quiz / Polls"), List.of("Projector / Screen"));

        assertThat(result.methods()).containsExactly("Quiz / Polls");
        assertThat(result.materials()).isEmpty();
        assertThat(result.sections().get(0).methods()).containsExactly("Quiz / Polls");
        assertThat(result.sections().get(0).materials()).containsExactly("Projector / Screen");
        assertThat(result.sections().get(0).steps()).containsExactly("10 min - Poll");
    }

    @Test
    void restrictToSelectionsLeavesActivitiesOpenWhenNoneSelected() {
        var block = new ActivityBlockDto("b1", "LEARNING_CYCLE", "Intro", "LG1", "obj", "desc",
                List.of("Group Discussion"), List.of("Laptops / Computers"), List.of(), 10);

        var result = GenerateTimetableUseCase.restrictToSelections(block, null, List.of());

        assertThat(result.methods()).containsExactly("Group Discussion");
        assertThat(result.materials()).isEmpty();
    }

    @Test
    void restrictToSelectionsDropsMethodsFromNonInstructionalPhases() {
        var section = new ActivitySectionDto("Wrap-up", 5, List.of("5 min - Wrap-up"),
                List.of("Quiz / Polls"), List.of());
        var block = new ActivityBlockDto("b1", "SUMMARY", "Summary & Wrap-up", "", "obj", "desc",
                List.of("Quiz / Polls"), List.of(), List.of(section), 5);

        var result = GenerateTimetableUseCase.restrictToSelections(block, List.of("Quiz / Polls"), List.of());

        assertThat(result.methods()).isEmpty();
        assertThat(result.sections().get(0).methods()).isEmpty();
    }

    @Test
    void normalizeEvaluateStepsMergesSplitQuestionsIntoOnePerBox() {
        var section = new ActivitySectionDto("Check", 10, List.of(
                "5 min - Goal 1 & 2 - Worked Problem: Solve a problem on decision regions.",
                "5 min - Goal 3 - Worked Problem: Solve a multiclass problem using the Iris dataset."), List.of(), List.of());
        var block = new ActivityBlockDto("b1", "EVALUATE", "Check Understanding", "", "", "",
                List.of("Worked Problem"), List.of(), List.of(section), 10);
        var slots = List.of(new GenerateTimetableUseCase.EvaluateSlot("Worked Problem", List.of(1, 2, 3), 10));

        var result = GenerateTimetableUseCase.normalizeEvaluateSteps(block, slots);

        assertThat(result.sections()).hasSize(1);
        assertThat(result.sections().get(0).steps()).containsExactly(
                "10 min - Goal 1, 2 & 3 - Worked Problem: Solve a problem on decision regions. "
                        + "Solve a multiclass problem using the Iris dataset.");
        assertThat(result.duration()).isEqualTo(10);
    }

    @Test
    void normalizeEvaluateStepsKeepsOneStepPerBoxInMappingOrder() {
        var section = new ActivitySectionDto("Check", 10, List.of(
                "4 min - Goal 3 & 4 - Debate: Argue which model fits better.",
                "6 min - Goal 1 - Quiz / Polls: Name the two parameters of a linear classifier."), List.of(), List.of());
        var block = new ActivityBlockDto("b1", "EVALUATE", "Check Understanding", "", "", "",
                List.of(), List.of(), List.of(section), 10);
        var slots = List.of(
                new GenerateTimetableUseCase.EvaluateSlot("Quiz / Polls", List.of(1, 2), 5),
                new GenerateTimetableUseCase.EvaluateSlot("Debate", List.of(3, 4), 5));

        var result = GenerateTimetableUseCase.normalizeEvaluateSteps(block, slots);

        assertThat(result.sections().get(0).steps()).containsExactly(
                "5 min - Goal 1 & 2 - Quiz / Polls: Name the two parameters of a linear classifier.",
                "5 min - Goal 3 & 4 - Debate: Argue which model fits better.");
        assertThat(result.methods()).containsExactly("Quiz / Polls", "Debate");
    }
    // ── Learning cycles: who does what ──────────────────────────────────────

    private static LearningGoalPlanDto goal(String id, String text, String bloom) {
        return new LearningGoalPlanDto(id, text, text, List.of(), List.of(), List.of(), bloom, null, null, List.of());
    }

    @Test
    void explainSectionNeverCarriesTheActivityOrAPoll() {
        var explain = new ActivitySectionDto("You explain", 10, List.of(
                "6 min - Explain the three parts of constructive alignment",
                "4 min - Quick poll: Which part is missing in this exam?"), List.of("Quiz / Polls"), List.of());
        var practice = new ActivitySectionDto("Participants Practice", 10, List.of(
                "10 min - Task: Rewrite two exam tasks as learning goals"), List.of("Think-Pair-Share"), List.of());
        var block = new ActivityBlockDto("b1", "LEARNING_CYCLE", "Alignment", "LG1", "", "",
                List.of("Think-Pair-Share"), List.of(), List.of(explain, practice), 20);

        var result = GenerateTimetableUseCase.separateExplainFromActivity(
                GenerateTimetableUseCase.withSingleMethod(block, "Think-Pair-Share"), "Think-Pair-Share");

        var first = result.sections().get(0);
        assertThat(first.methods()).isEmpty();
        // The poll is not the activity: it is dropped and its minutes stay with the explanation
        assertThat(first.steps()).containsExactly("10 min - Explain the three parts of constructive alignment");
        assertThat(first.duration()).isEqualTo(10);
        assertThat(result.sections().get(1).methods()).containsExactly("Think-Pair-Share");
    }

    @Test
    void aPollThatIsTheActivityBecomesItsOwnParticipantStep() {
        var explain = new ActivitySectionDto("You explain", 10, List.of(
                "7 min - Explain the levels of Bloom's taxonomy",
                "3 min - Clicker question: Which level is 'design'?"), List.of(), List.of());
        var practice = new ActivitySectionDto("Participants Practice", 5, List.of(
                "5 min - Task: Classify five exam tasks by level"), List.of("Quiz / Polls"), List.of());
        var block = new ActivityBlockDto("b1", "LEARNING_CYCLE", "Bloom", "LG1", "", "",
                List.of("Quiz / Polls"), List.of(), List.of(explain, practice), 15);

        var result = GenerateTimetableUseCase.separateExplainFromActivity(block, "Quiz / Polls");

        assertThat(result.sections().get(0).steps()).containsExactly("7 min - Explain the levels of Bloom's taxonomy");
        assertThat(result.sections().get(0).duration()).isEqualTo(7);
        assertThat(result.sections().get(1).steps()).containsExactly(
                "3 min - Clicker question: Which level is 'design'?",
                "5 min - Task: Classify five exam tasks by level");
        assertThat(result.sections().get(1).duration()).isEqualTo(8);
    }

    @Test
    void stepsDoNotNameTheEquipment() {
        assertThat(GenerateTimetableUseCase.stripEquipment("5 min - Show examples of exam goals using the projector."))
                .isEqualTo("5 min - Show examples of exam goals.");
        assertThat(GenerateTimetableUseCase.stripEquipment("3 min - Collect the answers on the whiteboard"))
                .isEqualTo("3 min - Collect the answers");
        assertThat(GenerateTimetableUseCase.stripEquipment("2 min - Show the model (projector) and explain it"))
                .isEqualTo("2 min - Show the model and explain it");
        assertThat(GenerateTimetableUseCase.stripEquipment("4 min - Explain the screening criteria"))
                .isEqualTo("4 min - Explain the screening criteria");
    }

    @Test
    void cycleRulesFocusOnTheGoalAndDescribeTheActivity() {
        var g = new LearningGoalPlanDto("g1", "Reconstruct exam goals", "Reconstruct exam goals", List.of("exam analysis"),
                List.of(), List.of(), "Create", null, null,
                List.of(new SubSkillDto("s2", "Rewrite a task as a goal", "Apply", null),
                        new SubSkillDto("s1", "Name the parts of a learning goal", "Remember", null)));

        String rules = GenerateTimetableUseCase.buildLearningCycleRules(2, g, "Concept Map");

        assertThat(rules).contains("Goal 2: \"Reconstruct exam goals\"");
        assertThat(rules).contains("Name the parts of a learning goal (Remember); Rewrite a task as a goal (Apply)");
        assertThat(rules).contains("never about the activity format");
        assertThat(rules).contains("How it works:").contains("[\"Concept Map\"]");
    }

    // ── Didactic order ───────────────────────────────────────────────────────

    @Test
    void levelOrderPutsFoundationsFirstAndKeepsTheLecturersOrderOtherwise() {
        var goals = List.of(goal("a", "Reconstruct exam goals", "Create"),
                goal("b", "Map exam analysis knowledge", "Analyze"),
                goal("c", "Explain constructive alignment", "Understand"));
        assertThat(GenerateTimetableUseCase.levelOrder(goals, List.of(1, 2, 3))).containsExactly(3, 2, 1);

        var unknown = List.of(goal("a", "A", "Create"), goal("b", "B", null));
        assertThat(GenerateTimetableUseCase.levelOrder(unknown, List.of(1, 2))).containsExactly(1, 2);
    }

    @Test
    void reorderCyclesMovesBlocksButKeepsBreaksInPlace() {
        var c1 = new SkeletonBlockDto("LEARNING_CYCLE", 1, 20, "A", null, List.of());
        var c2 = new SkeletonBlockDto("LEARNING_CYCLE", 2, 20, "B", null, List.of());
        var c3 = new SkeletonBlockDto("LEARNING_CYCLE", 3, 25, "C", null, List.of());
        var arrive = new SkeletonBlockDto("ARRIVE", 0, 5, "Arrive", null, null);
        var pause = new SkeletonBlockDto("BREAK", 0, 5, "Break", null, null);

        var result = GenerateTimetableUseCase.reorderCycles(List.of(arrive, c1, pause, c2, c3), List.of(3, 1, 2));

        assertThat(result).containsExactly(arrive, c3, pause, c1, c2);
    }

    @Test
    void generationTeachesPrerequisitesFirstAndTagsEachCycleWithItsGoal() throws Exception {
        LlmService llm = mock(LlmService.class);
        var goals = List.of(goal("a", "Reconstruct exam goals", "Create"), goal("b", "Explain constructive alignment", "Understand"));
        when(llm.orderGoals(anyString(), anyString())).thenReturn(List.of(2, 1));
        when(llm.hydrateActivityBlock(any(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(inv -> {
                    var explain = new ActivitySectionDto("You explain", 5, List.of("5 min - Explain it using the projector"), List.of(), List.of());
                    var practice = new ActivitySectionDto("Participants Practice", 5, List.of("5 min - Task: Do it"), List.of("Concept Mapping"), List.of());
                    return new ActivityBlockDto("x", "LEARNING_CYCLE", "Label", "", "", "", List.of("Concept Mapping"), List.of(), List.of(explain, practice), 10);
                });
        when(llm.generateSessionTitle(any(), anyString(), anyString(), anyString())).thenReturn("Title");

        var skeleton = new SessionSkeletonDto(List.of(
                new SkeletonBlockDto("LEARNING_CYCLE", 1, 10, "Reconstruct exam goals", null,
                        List.of(new SkeletonSectionDto("You explain", 5), new SkeletonSectionDto("Participants Practice", 5))),
                new SkeletonBlockDto("LEARNING_CYCLE", 2, 10, "Explain constructive alignment", null,
                        List.of(new SkeletonSectionDto("You explain", 5), new SkeletonSectionDto("Participants Practice", 5)))), null);
        var input = new WorkshopInputDto("T", 60, 20, "workshop", null, "", List.of("Concept Mapping", "Think-Pair-Share"),
                null, "Exam goal taxonomy: knowledge, skills, competences");

        var session = new GenerateTimetableUseCase(llm).execute(input, skeleton, goals, "Projector / Screen");

        assertThat(session.blocks()).extracting(ActivityBlockDto::learningGoal)
                .containsExactly("Explain constructive alignment", "Reconstruct exam goals");
        assertThat(session.blocks()).extracting(ActivityBlockDto::lgIndex).containsExactly(2, 1);
        assertThat(session.blocks()).extracting(ActivityBlockDto::goalTag).containsExactly("LG2", "LG1");
        assertThat(session.blocks().get(0).sections().get(0).steps()).containsExactly("5 min - Explain it");
        assertThat(session.blocks().get(0).sections().get(0).methods()).isEmpty();

        ArgumentCaptor<String> material = ArgumentCaptor.forClass(String.class);
        verify(llm, times(2)).hydrateActivityBlock(any(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), material.capture());
        assertThat(material.getAllValues()).allMatch(m -> m.contains("Exam goal taxonomy"));
    }

    @Test
    void oneRegeneratedCycleIsNotReordered() throws Exception {
        LlmService llm = mock(LlmService.class);
        when(llm.hydrateActivityBlock(any(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new ActivityBlockDto("x", "LEARNING_CYCLE", "L", "", "", "", List.of(), List.of(), List.of(), 10));
        when(llm.generateSessionTitle(any(), anyString(), anyString(), anyString())).thenReturn("Title");
        var skeleton = new SessionSkeletonDto(List.of(new SkeletonBlockDto("LEARNING_CYCLE", 2, 10, "B", null, List.of())), null);
        var goals = List.of(goal("a", "A", "Create"), goal("b", "B", "Remember"));

        var session = new GenerateTimetableUseCase(llm).execute(
                new WorkshopInputDto("T", 60, 20, "workshop", null, "", List.of()), skeleton, goals, "");

        verify(llm, never()).orderGoals(anyString(), anyString());
        assertThat(session.blocks().get(0).learningGoal()).isEqualTo("B");
    }

    @Test
    void materialIsShortenedAtABoundary() {
        String longText = "word ".repeat(8_000);
        String shortened = GenerateTimetableUseCase.materialForPrompt(longText);
        assertThat(shortened.length()).isLessThanOrEqualTo(GenerateTimetableUseCase.MAX_MATERIAL_CHARS + 40);
        assertThat(shortened).endsWith("[... material shortened]");
        assertThat(GenerateTimetableUseCase.materialForPrompt("  ")).isEmpty();
        assertThat(GenerateTimetableUseCase.materialForPrompt(" Taxonomy ")).isEqualTo("Taxonomy");
    }
}
