package de.tum.cit.hestia.teaching.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * The session settings sent with a generation request ({@code meta}).
 * {@code material} is the lecturer's own material (a taxonomy, a workflow, a text) the session is
 * built around; optional, and shortened before it goes into a prompt.
 * {@code language} ("de" or "en", optional) is the client's UI language: generated text follows it.
 * Without it the prompts behave as before (the model picks the language from the input).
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
        String material,
        String language
) {
    /** Settings without a UI language. */
    public WorkshopInputDto(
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
        this(title, duration, participants, sessionType, sessionTypeOther, studentBackground, selectedActivities, evaluateMappings, material, null);
    }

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
