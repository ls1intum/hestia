package de.tum.cit.hestia.teaching.service;

import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.Provider;
import de.tum.cit.hestia.teaching.dto.RefineGoalRequestDto;
import de.tum.cit.hestia.teaching.dto.WorkshopInputDto;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Generated text follows the client's UI language when the request names one ("de"/"en");
 * without it the prompt stays as it was and the model picks the language from the input.
 */
class LlmLanguageTest {

    private final List<LlmRequest> sent = new ArrayList<>();

    private final LlmGateway gateway = request -> {
        sent.add(request);
        return new LlmResponse("[]", null, "fake", Provider.LOGOS, null);
    };

    private final LlmService llm = new LlmService(gateway, new DefaultResourceLoader(), new MockEnvironment());

    private static WorkshopInputDto meta(String language) {
        return new WorkshopInputDto("T", 60, 20, "workshop", null, "", List.of(), null, null, language);
    }

    @Test
    void theSessionTitleFollowsTheUiLanguage() {
        llm.generateSessionTitle(meta("en"), "Workshop", "skeleton", "goals");
        llm.generateSessionTitle(meta("de"), "Workshop", "skeleton", "goals");

        assertTrue(sent.get(0).user().toString().contains("LANGUAGE: Write all text you generate in English."));
        assertTrue(sent.get(1).user().toString().contains("LANGUAGE: Write all text you generate in German"));
    }

    @Test
    void withoutALanguageThePromptIsUnchanged() {
        llm.generateSessionTitle(meta(null), "Workshop", "skeleton", "goals");
        llm.generateSessionTitle(new WorkshopInputDto("T", 60, 20, "workshop", null, "", List.of()), "Workshop", "skeleton", "goals");
        llm.generateSessionTitle(meta("fr"), "Workshop", "skeleton", "goals");

        sent.forEach(r -> assertFalse(r.user().toString().contains("LANGUAGE: Write all text"), r.user().toString()));
    }

    @Test
    void slidesFollowTheUiLanguage() {
        Map<String, Object> model = Map.of("blockLabel", "b", "duration", 10, "goalsList", "g",
                "methods", "m", "objective", "o", "schemaSnippet", "s", "sectionSteps", "x");
        try {
            llm.generatePptxSlide("activate", model, "en");
        } catch (RuntimeException ignored) {
            // the fake reply is no slide; only the request matters here
        }
        try {
            llm.generatePptxSlide("activate", model);
        } catch (RuntimeException ignored) {
            // as above
        }

        assertTrue(sent.get(0).user().toString().contains("in English."));
        assertFalse(sent.get(1).user().toString().contains("LANGUAGE: Write all text"));
    }

    @Test
    void refineKeepsTheGoalLanguageForTheSuggestedGoals() {
        RefineGoalRequestDto request = new RefineGoalRequestDto("Studierende können X erklären", Map.of());
        llm.refineGoal(request, "workshop", "", "", "en");
        llm.refineGoal(request, "workshop", "", "");

        assertTrue(sent.get(0).user().toString().contains("Write \"message\" in English; keep \"values\" in the language of the learning goal text."));
        assertFalse(sent.get(1).user().toString().contains("LANGUAGE OVERRIDE"));
    }
}
