package de.tum.cit.hestia.teaching.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import java.util.List;

/**
 * One timetable block. {@code learningGoal} and {@code lgIndex} are set by the server for a
 * learning cycle (one block = one learning goal): the goal's text and its 1-based number in the
 * session's goal list; null for other blocks.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ActivityBlockDto(
        String blockId,
        String phase,
        String phaseLabel,
        String goalTag,
        String objective,
        String description,
        List<String> methods,
        List<String> materials,
        List<ActivitySectionDto> sections,
        int duration,
        @JsonPropertyDescription("Set by the server; leave null")
        String learningGoal,
        @JsonPropertyDescription("Set by the server; leave null")
        Integer lgIndex
) {
    /** A block without a learning goal of its own (or before the server attached it). */
    public ActivityBlockDto(
            String blockId,
            String phase,
            String phaseLabel,
            String goalTag,
            String objective,
            String description,
            List<String> methods,
            List<String> materials,
            List<ActivitySectionDto> sections,
            int duration
    ) {
        this(blockId, phase, phaseLabel, goalTag, objective, description, methods, materials, sections, duration, null, null);
    }

    /** The same block with the learning goal it fulfils. */
    public ActivityBlockDto withLearningGoal(String goal, Integer index) {
        return new ActivityBlockDto(blockId, phase, phaseLabel, goalTag, objective, description, methods, materials,
                sections, duration, goal, index);
    }
}
