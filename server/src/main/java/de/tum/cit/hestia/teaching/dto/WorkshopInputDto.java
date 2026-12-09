package de.tum.cit.hestia.teaching.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * The session settings sent with a generation request ({@code meta}).
 * {@code material} is the lecturer's own material (a taxonomy, a workflow, a text) the session is
 * built around; optional, and shortened before it goes into a prompt.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkshopInputDto(
        String title,
        int duration,
        int participants,
        String sessionType,
        String sessionTypeOther,
        String studentBackground,
        List<String> selectedActivities,
        List<EvaluateMappingDto> evaluateMappings,
        String material
) {
    /** Settings without own material. */
    public WorkshopInputDto(
            String title,
            int duration,
            int participants,
            String sessionType,
            String sessionTypeOther,
            String studentBackground,
            List<String> selectedActivities,
            List<EvaluateMappingDto> evaluateMappings
    ) {
        this(title, duration, participants, sessionType, sessionTypeOther, studentBackground, selectedActivities, evaluateMappings, null);
    }

    /** Settings without an evaluate mapping yet. */
    public WorkshopInputDto(
            String title,
            int duration,
            int participants,
            String sessionType,
            String sessionTypeOther,
            String studentBackground,
            List<String> selectedActivities
    ) {
        this(title, duration, participants, sessionType, sessionTypeOther, studentBackground, selectedActivities, null, null);
    }
}
