package de.tum.cit.hestia.assessment.solution;

import de.tum.cit.hestia.assessment.taskblock.AnswerOption;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Prompt and tool for reading a model solution into the reference answers of an exam's tasks, and
 * the mapping of the model's answer back onto the tasks.
 */
final class SolutionPrompts {

    static final String TOOL_NAME = "submit_reference_answers";
    static final String TOOL_DESCRIPTION =
        "Submit the reference answer from the model solution for each task of the exam.";

    static final String SYSTEM_PROMPT = String.join("\n",
        "You read the model solution of a university exam and attach it to the exam's tasks.",
        "You get the exam's tasks (id, section, position, points, prompt, options) and the solution document.",
        "For every task the solution covers, call submit_reference_answers with the task's id and its",
        "reference answer, copied faithfully from the solution in the solution's language: the expected",
        "result, the key steps or arguments, and for choice tasks the correct options by their text.",
        "Put grading hints from the solution (points per step, accepted alternatives, common mistakes)",
        "into grading_notes. Do not invent answers: leave out tasks the solution does not cover.",
        "Match tasks by their number, label and content, not by page order alone.",
        "Write math as LaTeX delimited with $...$ or $$...$$.");

    private static final Map<String, Object> SCHEMA = buildSchema();

    private SolutionPrompts() {}

    static Map<String, Object> schema() {
        return SCHEMA;
    }

    private static Map<String, Object> buildSchema() {
        Map<String, Object> itemProps = new LinkedHashMap<>();
        itemProps.put("task_id", Map.of("type", "string", "description", "The task id from the task list."));
        itemProps.put("reference_answer", Map.of("type", "string",
            "description", "The task's answer according to the model solution."));
        itemProps.put("grading_notes", Map.of("type", "string",
            "description", "Optional grading hints from the solution: points per step, accepted alternatives."));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "object");
        item.put("additionalProperties", false);
        item.put("properties", itemProps);
        item.put("required", List.of("task_id", "reference_answer"));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("additionalProperties", false);
        schema.put("properties", Map.of("answers", Map.of("type", "array", "items", item)));
        schema.put("required", List.of("answers"));
        return schema;
    }

    /** The exam's tasks as the model sees them, in exam order. */
    static String taskList(List<TaskBlock> tasks) {
        List<String> lines = new ArrayList<>();
        lines.add("Tasks of the exam:");
        for (TaskBlock t : tasks) {
            List<String> meta = new ArrayList<>();
            meta.add("id=" + t.getId());
            if (t.getSection() != null && !t.getSection().isBlank()) meta.add("section=" + t.getSection().trim());
            meta.add("position=" + t.getPosition());
            meta.add("type=" + t.getType());
            if (t.getPoints() != null) meta.add("points=" + plain(t.getPoints()));
            lines.add("- (" + String.join(", ", meta) + ") " + (t.getPrompt() == null ? "" : t.getPrompt().trim()));
            if (t.getOptions() != null) {
                for (AnswerOption o : t.getOptions()) {
                    lines.add("    option: " + o.text());
                }
            }
        }
        lines.add("");
        lines.add("The model solution follows.");
        return String.join("\n", lines);
    }

    /**
     * The reference answers per task from the model's tool arguments. Entries for ids that are not
     * tasks of this exam, and empty answers, are ignored; grading notes are appended to the answer.
     */
    static Map<UUID, String> referenceAnswers(Map<String, Object> toolArgs, Set<UUID> taskIds) {
        Map<UUID, String> result = new LinkedHashMap<>();
        if (toolArgs == null || !(toolArgs.get("answers") instanceof List<?> answers)) {
            return result;
        }
        for (Object entry : answers) {
            if (!(entry instanceof Map<?, ?> answer)) continue;
            UUID id = uuid(answer.get("task_id"));
            String reference = text(answer.get("reference_answer"));
            if (id == null || !taskIds.contains(id) || reference == null) continue;
            String notes = text(answer.get("grading_notes"));
            result.put(id, notes == null ? reference : reference + "\n\nGrading notes: " + notes);
        }
        return result;
    }

    private static UUID uuid(Object raw) {
        if (!(raw instanceof String s)) return null;
        try {
            return UUID.fromString(s.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String text(Object raw) {
        return raw instanceof String s && !s.isBlank() ? s.trim() : null;
    }

    private static String plain(BigDecimal points) {
        return points.stripTrailingZeros().toPlainString();
    }
}
