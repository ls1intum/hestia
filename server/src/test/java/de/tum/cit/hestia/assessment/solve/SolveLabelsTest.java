package de.tum.cit.hestia.assessment.solve;

import static org.assertj.core.api.Assertions.assertThat;

import de.tum.cit.hestia.assessment.prompts.Prompts;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Models that answer with the prompt's labels ("t2", "b") instead of the ids still get their answers mapped. */
class SolveLabelsTest {

    private final String taskA = UUID.randomUUID().toString();
    private final String taskB = UUID.randomUUID().toString();
    private final String optA1 = UUID.randomUUID().toString();
    private final String optA2 = UUID.randomUUID().toString();
    private final String optB1 = UUID.randomUUID().toString();
    private final String optB2 = UUID.randomUUID().toString();

    // Given in reverse order: labels follow the prompt, which sorts by position.
    private final List<Prompts.TaskBlockPromptInfo> subset = List.of(
        task(taskB, 2, optB1, optB2),
        task(taskA, 1, optA1, optA2));

    @Test
    void taskLabelsAndOptionLettersMapOntoTheIdsByPromptOrder() {
        List<Map<String, Object>> resolved = SolveCore.resolveLabels(List.of(
            Map.of("task_id", "t1", "selected_option_ids", List.of("b")),
            Map.of("task_id", "[t2]", "selected_option_ids", List.of("A)"))), subset);

        assertThat(resolved.get(0)).containsEntry("task_id", taskA).containsEntry("selected_option_ids", List.of(optA2));
        assertThat(resolved.get(1)).containsEntry("task_id", taskB).containsEntry("selected_option_ids", List.of(optB1));
    }

    @Test
    void realIdsPassThroughAndUnknownLabelsStayUnmatched() {
        List<Map<String, Object>> resolved = SolveCore.resolveLabels(List.of(
            Map.of("task_id", taskB, "selected_option_ids", List.of(optB2)),
            Map.of("task_id", "t9", "selected_option_ids", List.of("z"))), subset);

        assertThat(resolved.get(0)).containsEntry("task_id", taskB).containsEntry("selected_option_ids", List.of(optB2));
        assertThat(resolved.get(1)).containsEntry("task_id", "t9");
    }

    @Test
    void aBareNumberIsNotTakenForATaskLabel() {
        List<Map<String, Object>> resolved = SolveCore.resolveLabels(List.of(
            Map.of("task_id", "2", "selected_option_ids", List.of(optB1))), subset);

        assertThat(resolved.get(0)).containsEntry("task_id", "2");
    }

    @Test
    void aTaskAnsweredByLabelAndByIdKeepsOnlyTheFirstAnswer() {
        List<Map<String, Object>> resolved = SolveCore.resolveLabels(List.of(
            Map.of("task_id", "t1", "selected_option_ids", List.of("b")),
            Map.of("task_id", taskA, "selected_option_ids", List.of(optA1)),
            Map.of("task_id", taskB, "selected_option_ids", List.of(optB2))), subset);

        assertThat(resolved).hasSize(2);
        assertThat(resolved.get(0)).containsEntry("task_id", taskA).containsEntry("selected_option_ids", List.of(optA2));
        assertThat(resolved.get(1)).containsEntry("task_id", taskB);
    }

    @Test
    void theLogShowsOnlyTheShapeOfReturnedIds() {
        String shapes = SolveSectionService.idShapes(List.of(
            Map.of("task_id", taskA), Map.of("task_id", "t2"), Map.of("task_id", "Explain the t-test")));

        assertThat(shapes).isEqualTo("uuid=1 label=1 other=1");
    }

    private static Prompts.TaskBlockPromptInfo task(String id, int position, String... optionIds) {
        List<Prompts.AnswerOptionPromptInfo> options = java.util.Arrays.stream(optionIds)
            .map(o -> new Prompts.AnswerOptionPromptInfo(o, "option " + o.substring(0, 4))).toList();
        return new Prompts.TaskBlockPromptInfo(id, null, position, "single_choice", "Question " + position, options, 1.0);
    }
}
