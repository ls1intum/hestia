package de.tum.cit.hestia.teaching.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.tum.cit.hestia.teaching.dto.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.ModelRef;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
public class LlmService {

    private static final Logger log = LoggerFactory.getLogger(LlmService.class);

    private static final String MODULE = "teaching";

    private final LlmGateway gateway;
    private final ResourceLoader resourceLoader;
    private final LlmRequest.Limits limits;

    @Value("${llm.secondary-model:}")
    private String secondaryModel;

    /**
     * A model call that hangs must fail instead of holding a session's generation lock, and a failing
     * call is retried once, so every call carries its own limits ({@code teaching.llm.*}) instead of
     * the application-wide ones, which are set for the long extraction runs of materials.
     */
    public LlmService(LlmGateway gateway, ResourceLoader resourceLoader, Environment env) {
        this.gateway = gateway;
        this.resourceLoader = resourceLoader;
        this.limits = new LlmRequest.Limits(
                duration(env, "teaching.llm.connect-timeout", "10s"),
                duration(env, "teaching.llm.read-timeout", "90s"),
                env.getProperty("teaching.llm.retry.max-attempts", Integer.class, 2));
    }

    private static Duration duration(Environment env, String key, String fallback) {
        return DurationStyle.detectAndParse(env.getProperty(key, fallback));
    }

    private String readTemplate(String name) {
        try {
            Resource resource = resourceLoader.getResource("classpath:prompts/" + name + ".st");
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Could not load prompt template " + name, e);
        }
    }

    private <T> T callWithStructuredOutput(String purpose, String systemTemplateName, String userTemplateName, Map<String, Object> model, BeanOutputConverter<T> converter, boolean useSecondary) {
        String systemText = new PromptTemplate(readTemplate(systemTemplateName)).render(model);
        String userText = new PromptTemplate(readTemplate(userTemplateName)).render(model);
        
        if (converter != null) {
            userText = userText + "\n\n" + converter.getFormat();
        }

        log.debug("Calling LLM (system: {}, user: {})", systemTemplateName, userTemplateName);
        LlmRequest request = LlmRequest.of(MODULE, purpose, userText).withSystem(systemText).withLimits(limits);
        if (useSecondary && secondaryModel != null && !secondaryModel.isBlank()) {
            request = request.withModel(ModelRef.logos(secondaryModel));
        }
        String output = gateway.chat(request).text();
        if (converter == null) {
            return (T) output;
        }
        
        try {
            return converter.convert(output);
        } catch (Exception e) {
            // Shortened and on one line: the output contains user text
            String preview = String.valueOf(output).replaceAll("[\\r\\n]+", " ");
            log.error("Failed to parse LLM output ({} chars): {}", String.valueOf(output).length(),
                    preview.length() > 500 ? preview.substring(0, 500) + "…" : preview);
            throw new RuntimeException("LLM output parsing failed", e);
        }
    }

    
    public List<GoalSuggestionDto> refineGoal(RefineGoalRequestDto request, String sessionType, String studentBackground, String subSkillsContext) {
        BeanOutputConverter<List<GoalSuggestionDto>> converter = new BeanOutputConverter<>(new ParameterizedTypeReference<List<GoalSuggestionDto>>() {});
        return callWithStructuredOutput("refine-goal", "refine-learning-goal-system", "refine-learning-goal-user",
                Map.of("sessionType", sessionType,
                       "studentBackground", studentBackground != null ? studentBackground : "",
                       "goal", request.goal(),
                       "subSkillsContext", subSkillsContext != null ? subSkillsContext : ""),
                converter, false);
    }
    
    
    public List<String> fixGoalsGrammar(List<String> goals) {
        BeanOutputConverter<List<String>> converter = new BeanOutputConverter<>(new ParameterizedTypeReference<List<String>>() {});
        
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < goals.size(); i++) {
            sb.append(i + 1).append(". ").append(goals.get(i)).append("\n");
        }
        
        return callWithStructuredOutput("fix-goals-grammar", "fix-goals-grammar-system", "fix-goals-grammar-user",
                Map.of("goals", sb.toString()),
                converter, false);
    }
    
    public String generateSessionTitle(WorkshopInputDto meta, String sessionTypeLabel, String skeletonStr, String goalsStr) {
        return callWithStructuredOutput("session-title", "generate-session-title-system", "generate-session-title-user",
                Map.of("sessionType", sessionTypeLabel,
                       "duration", meta.duration(),
                       "participants", meta.participants(),
                       "studentBackground", meta.studentBackground() != null ? meta.studentBackground() : "",
                       "learningGoals", goalsStr != null ? goalsStr : "",
                       "skeleton", skeletonStr != null ? skeletonStr : ""),
                null, false);
    }
    
    public ActivityBlockDto hydrateActivityBlock(WorkshopInputDto meta, String sessionTypeLabel, String selectedActivitiesStr, String learningGoalsStr, String skeletonBlocksStr, String targetBlockStr, String evaluateRules, String availableMaterials, String lecturerMaterial) {
        BeanOutputConverter<ActivityBlockDto> converter = new BeanOutputConverter<>(ActivityBlockDto.class);
        return callWithStructuredOutput("timetable-block", "generate-timetable-block-system", "generate-timetable-block-user",
                Map.ofEntries(
                       Map.entry("sessionType", sessionTypeLabel),
                       Map.entry("duration", meta.duration()),
                       Map.entry("participants", meta.participants()),
                       Map.entry("studentBackground", meta.studentBackground() != null ? meta.studentBackground() : ""),
                       Map.entry("selectedActivities", selectedActivitiesStr != null ? selectedActivitiesStr : ""),
                       Map.entry("learningGoals", learningGoalsStr != null ? learningGoalsStr : ""),
                       Map.entry("skeletonBlocks", skeletonBlocksStr != null ? skeletonBlocksStr : ""),
                       Map.entry("targetBlock", targetBlockStr != null ? targetBlockStr : ""),
                       Map.entry("availableMaterials", availableMaterials != null ? availableMaterials : ""),
                       Map.entry("evaluateRules", evaluateRules != null ? evaluateRules : ""),
                       Map.entry("lecturerMaterial", lecturerMaterial != null && !lecturerMaterial.isBlank() ? lecturerMaterial : "NONE")
                ),
                converter, false);
    }

    /** The order in which to teach the goals (1-based goal numbers), prerequisites first. */
    public List<Integer> orderGoals(String goalsStr, String lecturerMaterial) {
        BeanOutputConverter<List<Integer>> converter = new BeanOutputConverter<>(new ParameterizedTypeReference<List<Integer>>() {});
        return callWithStructuredOutput("timetable-order", "generate-timetable-order-system", "generate-timetable-order-user",
                Map.of("goals", goalsStr != null ? goalsStr : "",
                       "lecturerMaterial", lecturerMaterial != null && !lecturerMaterial.isBlank() ? lecturerMaterial : "NONE"),
                converter, false);
    }

    public List<Map<String, Object>> generatePptxSlides(String type, Map<String, Object> model) {
        BeanOutputConverter<List<Map<String, Object>>> converter = new BeanOutputConverter<>(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
        return callWithStructuredOutput("slide-block", "generate-slide-block-" + type + "-system", "generate-slide-block-" + type + "-user", model, converter, true);
    }

    public Map<String, Object> generatePptxSlide(String type, Map<String, Object> model) {
        BeanOutputConverter<Map<String, Object>> converter = new BeanOutputConverter<>(new ParameterizedTypeReference<Map<String, Object>>() {});
        return callWithStructuredOutput("slide-block", "generate-slide-block-" + type + "-system", "generate-slide-block-" + type + "-user", model, converter, true);
    }

    /** Extracts the planning facts (title, date, times, participants, …) from a pasted invitation. */
    public InvitationDetailsDto parseInvitation(String invitation, String today) {
        BeanOutputConverter<InvitationDetailsDto> converter = new BeanOutputConverter<>(InvitationDetailsDto.class);
        return callWithStructuredOutput("parse-invitation", "parse-invitation-system", "parse-invitation-user",
                Map.of("invitation", invitation, "today", today),
                converter, false);
    }
}
