package de.tum.cit.hestia.teaching.usecase;

import de.tum.cit.hestia.teaching.dto.*;
import de.tum.cit.hestia.teaching.service.LlmService;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import de.tum.cit.hestia.core.OrgContext;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class GenerateTimetableUseCase {

    private static final Logger log = LoggerFactory.getLogger(GenerateTimetableUseCase.class);

    private final LlmService llm;
    private final ExecutorService llmExecutor = Executors.newFixedThreadPool(20);

    public GenerateTimetableUseCase(LlmService llm) {
        this.llm = llm;
    }

    public WorkshopSessionDto execute(WorkshopInputDto input,
                                      SessionSkeletonDto skeleton,
                                      List<LearningGoalPlanDto> goals,
                                      String availableMaterials
                                      ) throws Exception {


        ObjectMapper mapper = new ObjectMapper();

        String sessionTypeLabel = "workshop".equals(input.sessionType()) ? "interactive workshop" : "university lecture";
        String lecturerMaterial = materialForPrompt(input.material());

        // Teach prerequisites first: the learning cycles are put into a didactic order
        List<SkeletonBlockDto> skeletonBlocks = skeleton.blocks() != null ? skeleton.blocks() : List.of();
        List<Integer> cycleGoals = cycleGoalNumbers(skeletonBlocks, goals);
        List<Integer> teachingOrder = teachingOrder(goals, cycleGoals, lecturerMaterial);
        skeletonBlocks = reorderCycles(skeletonBlocks, teachingOrder);

        String goalsString = goalsForPrompt(goals, teachingOrder);

        // No selected activities means no restriction (null); otherwise methods the user
        // picked explicitly in the evaluate mapping count as selected too
        boolean activitiesRestricted = input.selectedActivities() != null && !input.selectedActivities().isEmpty();
        List<String> selectedActivities = null;
        if (activitiesRestricted) {
            selectedActivities = new ArrayList<>(input.selectedActivities());
            if (input.evaluateMappings() != null) {
                for (var m : input.evaluateMappings()) {
                    if (m.method() != null) selectedActivities.add(m.method());
                }
            }
        }
        List<String> allowedActivities = selectedActivities;
        List<String> materials = parseMaterials(availableMaterials);
        String materialsStr = materials.isEmpty() ? "NONE" : String.join(", ", materials);

        List<ActivityBlockDto> generatedBlocks = new ArrayList<>();
        List<Future<ActivityBlockDto>> blockFutures = new ArrayList<>();

        if (!skeletonBlocks.isEmpty()) {

            // Filter out 0-duration sections from the skeleton blocks before sending to LLM
            List<SkeletonBlockDto> filteredBlocks = skeletonBlocks.stream()
                    .map(block -> {
                        if (block.sections() == null || block.sections().isEmpty())
                            return block;
                        var filteredSections = block.sections().stream()
                                .filter(s -> s.duration() > 0)
                                .collect(Collectors.toList());
                        return new SkeletonBlockDto(
                                block.phase(), block.lgIndex(), block.duration(),
                                block.title(), block.description(), filteredSections);
                    })
                    .collect(Collectors.toList());

            SessionSkeletonDto filteredSkeleton = new SessionSkeletonDto(
                    filteredBlocks, skeleton.sessionId());

            String skeletonBlocksStr = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(filteredSkeleton.blocks());

            for (SkeletonBlockDto block : filteredBlocks) {
                // Prepare stringified values for LLM
                String targetBlockStr = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(block);
                String selectedActivitiesStr = activitiesRestricted ? String.join(", ", input.selectedActivities()) : "ANY";

                boolean isCycle = "LEARNING_CYCLE".equalsIgnoreCase(block.phase());
                LearningGoalPlanDto cycleGoal = isCycle ? goalOf(block, goals) : null;
                String cycleActivity = learningCycleActivity(block, goals, input.selectedActivities());
                List<EvaluateSlot> evaluateSlots = evaluateSlots(block, goals, input);

                Future<ActivityBlockDto> future = llmExecutor.submit(OrgContext.wrap((Callable<ActivityBlockDto>) () -> {
                    String rules = isCycle
                            ? buildLearningCycleRules(block.lgIndex(), cycleGoal, cycleActivity)
                            : buildEvaluateRules(evaluateSlots);
                    ActivityBlockDto hydrated = llm.hydrateActivityBlock(input, sessionTypeLabel, selectedActivitiesStr, goalsString, skeletonBlocksStr, targetBlockStr, rules, materialsStr, lecturerMaterial);
                    ActivityBlockDto restricted = restrictToSelections(hydrated, allowedActivities, materials);
                    ActivityBlockDto shaped;
                    if (isCycle) {
                        shaped = separateExplainFromActivity(cycleActivity != null ? withSingleMethod(restricted, cycleActivity) : restricted, cycleActivity);
                        if (shaped != null && cycleGoal != null) {
                            shaped = withGoalTag(shaped, "LG" + block.lgIndex()).withLearningGoal(cycleGoal.goal(), block.lgIndex());
                        }
                    } else {
                        shaped = normalizeEvaluateSteps(restricted, evaluateSlots);
                    }
                    return withoutEquipmentMentions(shaped);
                }));
                blockFutures.add(future);
            }

            // Wait for all async block generations to complete
            for (Future<ActivityBlockDto> f : blockFutures) {
                generatedBlocks.add(f.get());
            }
        }

        // Generate a concise session title
        String skeletonBlocksStr = "";
        try {
            skeletonBlocksStr = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(skeletonBlocks);
        } catch(Exception e) {}

        String title = llm.generateSessionTitle(input, sessionTypeLabel, skeletonBlocksStr, goalsString).trim();


        return new WorkshopSessionDto(
                UUID.randomUUID().toString(),
                title,
                input.studentBackground(),
                generatedBlocks,
                null
        );
    }

    // ── Goals in the prompt and their teaching order ─────────────────────────

    /** Longest own material that goes into a prompt; longer material is cut at a line or word boundary. */
    static final int MAX_MATERIAL_CHARS = 20_000; // the client's MAX_MATERIAL_CHARS

    /** The lecturer's own material, trimmed and shortened to {@link #MAX_MATERIAL_CHARS}; "" when there is none. */
    static String materialForPrompt(String material) {
        if (material == null || material.isBlank()) return "";
        String text = material.strip();
        if (text.length() <= MAX_MATERIAL_CHARS) return text;
        String cut = text.substring(0, MAX_MATERIAL_CHARS);
        int boundary = Math.max(cut.lastIndexOf('\n'), cut.lastIndexOf(' '));
        if (boundary > MAX_MATERIAL_CHARS / 2) cut = cut.substring(0, boundary);
        // Do not leave half of a surrogate pair at the end
        if (!cut.isEmpty() && Character.isHighSurrogate(cut.charAt(cut.length() - 1))) cut = cut.substring(0, cut.length() - 1);
        return cut.stripTrailing() + "\n[... material shortened]";
    }

    /** The goals as the block prompts see them, in teaching order, each keeping its number in the session. */
    static String goalsForPrompt(List<LearningGoalPlanDto> goals, List<Integer> teachingOrder) {
        if (goals == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("For each learning goal below: match the complexity of generated content and activities to its Bloom's/SOLO level; ")
                .append("use its listed content and sub-skills as the core content to teach in that goal's \"You explain\" section, in the listed order (foundations first); ")
                .append("treat its suggested activity only as a content idea for that goal's practice activity: deliver it through one of the SELECTED ACTIVITIES using only the AVAILABLE MATERIALS, and never introduce an activity type that is not selected.\n\n");
        List<Integer> order = new ArrayList<>(teachingOrder != null ? teachingOrder : List.of());
        for (int n = 1; n <= goals.size(); n++) {
            if (!order.contains(n)) order.add(n);
        }
        for (int n : order) {
            var g = goals.get(n - 1);
            sb.append("Goal ").append(n).append(": ").append(g.goal());
            if (g.bloomLevel() != null && !g.bloomLevel().isBlank()) {
                sb.append(" [Bloom's Level: ").append(g.bloomLevel()).append("]");
            }
            if (g.soloLevel() != null && !g.soloLevel().isBlank()) {
                sb.append(" [Target SOLO Level: ").append(g.soloLevel()).append("]");
            }
            sb.append("\n");
            if (g.prerequisites() != null && !g.prerequisites().isEmpty()) {
                sb.append("  Content to teach: ").append(String.join("; ", g.prerequisites())).append("\n");
            }
            List<String> subSkills = subSkillsInOrder(g);
            if (!subSkills.isEmpty()) {
                sb.append("  Sub-skills and knowledge (foundations first): ").append(String.join("; ", subSkills)).append("\n");
            }
            if (g.achieveActivities() != null && !g.achieveActivities().isEmpty()) {
                sb.append("  Suggested learning-cycle activity: ").append(String.join("; ", g.achieveActivities())).append("\n");
            }
        }
        return sb.toString();
    }

    /** A goal's sub-skills, lowest Bloom's level first (unknown levels keep their place at the end). */
    static List<String> subSkillsInOrder(LearningGoalPlanDto goal) {
        if (goal == null || goal.subSkills() == null) return List.of();
        return goal.subSkills().stream()
                .filter(s -> s != null && s.text() != null && !s.text().isBlank())
                .sorted(Comparator.comparingInt(s -> {
                    int bloom = ActivityRecommender.bloomIndex(s.bloomLevel());
                    return bloom < 0 ? Integer.MAX_VALUE : bloom;
                }))
                .map(s -> s.text().strip() + (s.bloomLevel() != null && !s.bloomLevel().isBlank() ? " (" + s.bloomLevel() + ")" : ""))
                .collect(Collectors.toList());
    }

    /** The goal numbers (1-based) of the learning cycle blocks, in skeleton order. */
    static List<Integer> cycleGoalNumbers(List<SkeletonBlockDto> blocks, List<LearningGoalPlanDto> goals) {
        if (blocks == null || goals == null) return List.of();
        return blocks.stream()
                .filter(b -> "LEARNING_CYCLE".equalsIgnoreCase(b.phase()) && b.lgIndex() >= 1 && b.lgIndex() <= goals.size())
                .map(SkeletonBlockDto::lgIndex)
                .collect(Collectors.toList());
    }

    /**
     * The order in which the learning cycles' goals are taught: asks the model for a prerequisite-first
     * order and falls back to {@link #levelOrder} when the call fails or its answer is not a permutation
     * of the cycles' goals. With fewer than two cycles (e.g. one block regenerated) nothing is reordered.
     */
    List<Integer> teachingOrder(List<LearningGoalPlanDto> goals, List<Integer> cycleGoals, String lecturerMaterial) {
        if (cycleGoals.size() < 2 || new HashSet<>(cycleGoals).size() != cycleGoals.size()) return cycleGoals;
        try {
            StringBuilder sb = new StringBuilder();
            for (int n : cycleGoals) {
                var g = goals.get(n - 1);
                sb.append(n).append(". ").append(g.goal());
                if (g.bloomLevel() != null && !g.bloomLevel().isBlank()) sb.append(" [Bloom's: ").append(g.bloomLevel()).append("]");
                if (g.soloLevel() != null && !g.soloLevel().isBlank()) sb.append(" [SOLO: ").append(g.soloLevel()).append("]");
                sb.append("\n");
                if (g.prerequisites() != null && !g.prerequisites().isEmpty()) {
                    sb.append("   Prerequisites: ").append(String.join("; ", g.prerequisites())).append("\n");
                }
                List<String> subSkills = subSkillsInOrder(g);
                if (!subSkills.isEmpty()) sb.append("   Sub-skills: ").append(String.join("; ", subSkills)).append("\n");
            }
            List<Integer> answer = llm.orderGoals(sb.toString(), lecturerMaterial);
            if (answer != null && answer.size() == cycleGoals.size() && new HashSet<>(answer).equals(new HashSet<>(cycleGoals))) {
                return answer;
            }
            log.warn("Goal order from the model was not a permutation of the goals; using the levels instead");
        } catch (Exception e) {
            // The order is an improvement, not a requirement: fall back to the levels
            log.warn("Goal order could not be generated; using the levels instead: {}", e.getMessage());
        }
        return levelOrder(goals, cycleGoals);
    }

    /**
     * Lower Bloom's (then SOLO) levels first, the lecturer's order among equal levels. Keeps the
     * lecturer's order when a goal's level is unknown, since its place cannot be judged.
     */
    static List<Integer> levelOrder(List<LearningGoalPlanDto> goals, List<Integer> cycleGoals) {
        boolean allBloom = cycleGoals.stream().allMatch(n -> ActivityRecommender.bloomIndex(goals.get(n - 1).bloomLevel()) >= 0);
        boolean allSolo = cycleGoals.stream().allMatch(n -> ActivityRecommender.soloIndex(goals.get(n - 1).soloLevel()) >= 0);
        if (!allBloom && !allSolo) return cycleGoals;
        Comparator<Integer> byBloom = Comparator.comparingInt(n -> allBloom ? ActivityRecommender.bloomIndex(goals.get(n - 1).bloomLevel()) : 0);
        Comparator<Integer> bySolo = Comparator.comparingInt(n -> allSolo ? ActivityRecommender.soloIndex(goals.get(n - 1).soloLevel()) : 0);
        return cycleGoals.stream().sorted(byBloom.thenComparing(bySolo)).collect(Collectors.toList()); // stable
    }

    /**
     * Puts the learning cycle blocks into the teaching order: the cycles keep their positions in the
     * timetable (breaks and other blocks stay where they are), and the i-th cycle position gets the
     * block of the i-th goal of {@code order}, with its title, sections and minutes.
     */
    static List<SkeletonBlockDto> reorderCycles(List<SkeletonBlockDto> blocks, List<Integer> order) {
        if (blocks == null || order == null || order.size() < 2) return blocks;
        Map<Integer, SkeletonBlockDto> byGoal = new LinkedHashMap<>();
        for (var b : blocks) {
            if ("LEARNING_CYCLE".equalsIgnoreCase(b.phase()) && order.contains(b.lgIndex())) byGoal.putIfAbsent(b.lgIndex(), b);
        }
        if (byGoal.size() != order.size()) return blocks;
        List<SkeletonBlockDto> result = new ArrayList<>();
        int next = 0;
        for (var b : blocks) {
            boolean cycleSlot = "LEARNING_CYCLE".equalsIgnoreCase(b.phase()) && byGoal.get(b.lgIndex()) == b;
            result.add(cycleSlot ? byGoal.get(order.get(next++)) : b);
        }
        return result;
    }

    private static LearningGoalPlanDto goalOf(SkeletonBlockDto block, List<LearningGoalPlanDto> goals) {
        if (goals == null) return null;
        int idx = block.lgIndex() - 1;
        return idx >= 0 && idx < goals.size() ? goals.get(idx) : null;
    }

    
    /** One assessment box of the Check Understanding block: an activity, the goals it covers and its minutes. */
    record EvaluateSlot(String method, List<Integer> goalNumbers, int minutes) {
        /** The step prefix the client parses, e.g. "Goal 1, 2 & 3 - Worked Problem". */
        String label() {
            List<String> nums = goalNumbers.stream().map(String::valueOf).collect(Collectors.toList());
            String goalsPart = nums.size() == 1 ? nums.get(0)
                    : String.join(", ", nums.subList(0, nums.size() - 1)) + " & " + nums.get(nums.size() - 1);
            return "Goal " + goalsPart + " - " + method;
        }
    }

    /** The user's activity-to-goal mapping, or the Bloom's/SOLO default when there is none. */
    private List<EvaluateMappingDto> resolveEvaluateMappings(List<LearningGoalPlanDto> goals, WorkshopInputDto meta) {
        var evaluateMappings = meta.evaluateMappings();
        if ((evaluateMappings == null || evaluateMappings.isEmpty()) && goals != null && !goals.isEmpty()) {
            // Goals that end up with the same activity share one assessment, like a user-made mapping
            Map<String, List<String>> goalsByMethod = new LinkedHashMap<>();
            for (int i = 0; i < goals.size(); i++) {
                var g = goals.get(i);
                List<String> selected = meta.selectedActivities() != null ? meta.selectedActivities() : List.of();
                // A formative check that fits the goal's level (never a practice format such as
                // Hands-on Practice); the goal's own assessment activity only if it is a check too
                String method = ActivityRecommender.recommendCheck(g, selected);
                if (ActivityRecommender.QUICK_CHECK.equals(method) && g.assessActivities() != null && !g.assessActivities().isEmpty()) {
                    String own = selected.isEmpty() ? g.assessActivities().get(0) : matchSelection(g.assessActivities().get(0), selected);
                    if (ActivityRecommender.isCheckFormat(own)) method = own;
                }
                goalsByMethod.computeIfAbsent(method, k -> new ArrayList<>()).add(g.id());
            }
            evaluateMappings = new ArrayList<>();
            for (var e : goalsByMethod.entrySet()) {
                evaluateMappings.add(new EvaluateMappingDto(e.getKey(), e.getValue()));
            }
        }
        return evaluateMappings != null ? evaluateMappings : List.of();
    }

    /** Turns the mapping into boxes with goal numbers and minutes that add up to the block's duration. */
    private List<EvaluateSlot> evaluateSlots(SkeletonBlockDto targetBlock, List<LearningGoalPlanDto> goals, WorkshopInputDto meta) {
        if (!"EVALUATE".equalsIgnoreCase(targetBlock.phase()) || goals == null) return List.of();
        List<EvaluateSlot> slots = new ArrayList<>();
        List<EvaluateMappingDto> mappings = resolveEvaluateMappings(goals, meta).stream()
                .filter(m -> m.method() != null && m.lgIds() != null && !m.lgIds().isEmpty())
                .collect(Collectors.toList());
        if (mappings.isEmpty()) return slots;

        int total = targetBlock.duration() > 0 ? targetBlock.duration() : 10;
        int base = Math.max(1, total / mappings.size());
        int remainder = Math.max(0, total - base * mappings.size());
        for (int m = 0; m < mappings.size(); m++) {
            List<Integer> nums = new ArrayList<>();
            for (String id : mappings.get(m).lgIds()) {
                for (int i = 0; i < goals.size(); i++) {
                    if (goals.get(i).id().equals(id)) nums.add(i + 1);
                }
            }
            if (nums.isEmpty()) continue;
            Collections.sort(nums);
            slots.add(new EvaluateSlot(mappings.get(m).method(), nums, base + (m < remainder ? 1 : 0)));
        }
        return slots;
    }

    private String buildEvaluateRules(List<EvaluateSlot> slots) {
        if (slots.isEmpty()) return "";
        var sb = new StringBuilder();
        sb.append("The user has mapped evaluation activities to learning goals. Each activity is ONE assessment that checks all of its goals together.\n");
        sb.append("This block CHECKS understanding, it is not practice: every step is a short formative check with an answer that can be checked on the spot ")
                .append("(e.g. one short question answered individually, explaining the answer to a neighbour, a quick self-test), ")
                .append("run in the format of its activity. Never a new exercise, project or open-ended practice task.\n");
        for (String method : slots.stream().map(EvaluateSlot::method).distinct().collect(Collectors.toList())) {
            String description = ActivityRecommender.describe(method);
            if (description != null) sb.append("- ").append(method).append(": ").append(description).append("\n");
        }
        sb.append("\n");
        sb.append("CRITICAL INSTRUCTION FOR STEPS ARRAY FORMATTING:\n");
        sb.append("Return EXACTLY ").append(slots.size()).append(slots.size() == 1 ? " step" : " steps")
                .append(", in this order, by replacing <...> with ONE combined question or task:\n");
        for (var slot : slots) {
            sb.append("  \"").append(slot.minutes()).append(" min - ").append(slot.label())
                    .append(": <one question or task that checks ")
                    .append(slot.goalNumbers().size() == 1 ? "this goal" : "all of these goals together")
                    .append(">\"\n");
        }
        sb.append("Keep each prefix exactly as given. Do NOT split a step into several questions, and do NOT add any other steps.\n");
        return sb.toString();
    }

    private static final Pattern EVALUATE_STEP = Pattern.compile(
            "^(?:\\d+\\s*(?:min|m)[\\s—:-]*)?(?:(?:Prompt\\s+)?(?:LG|Goal)s?\\s*([\\d\\s&,and]+))?\\s*(?:[·•\\-]\\s*\\[?[^\\]:]*\\]?)?:?\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);

    /**
     * Rebuilds the Check Understanding steps so there is exactly one per mapped activity,
     * whatever the LLM returned: questions written for the same activity are joined into one.
     */
    static ActivityBlockDto normalizeEvaluateSteps(ActivityBlockDto block, List<EvaluateSlot> slots) {
        if (block == null || slots.isEmpty()) return block;
        List<String> allSteps = block.sections() == null ? List.of() : block.sections().stream()
                .flatMap(s -> s.steps() == null ? Stream.<String>empty() : s.steps().stream())
                .collect(Collectors.toList());

        List<List<String>> questions = new ArrayList<>();
        slots.forEach(s -> questions.add(new ArrayList<>()));
        List<String> unmatched = new ArrayList<>();
        for (String step : allSteps) {
            var m = EVALUATE_STEP.matcher(step.trim());
            List<Integer> nums = new ArrayList<>();
            String question = step.trim();
            if (m.matches()) {
                if (m.group(1) != null) {
                    var digits = Pattern.compile("\\d+").matcher(m.group(1));
                    while (digits.find()) nums.add(Integer.parseInt(digits.group()));
                }
                question = m.group(2).trim();
            }
            if (question.isEmpty()) continue;
            int target = -1;
            for (int i = 0; i < slots.size() && target < 0; i++) {
                for (int n : nums) {
                    if (slots.get(i).goalNumbers().contains(n)) { target = i; break; }
                }
            }
            if (target >= 0) questions.get(target).add(question); else unmatched.add(question);
        }
        // Questions without a goal number fill boxes that got nothing, in order
        for (int i = 0; i < slots.size() && !unmatched.isEmpty(); i++) {
            if (questions.get(i).isEmpty()) questions.get(i).add(unmatched.remove(0));
        }

        List<String> steps = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) {
            var slot = slots.get(i);
            String question = questions.get(i).isEmpty()
                    ? "Question to be added"
                    : String.join(" ", questions.get(i));
            steps.add(slot.minutes() + " min - " + slot.label() + ": " + question);
        }
        int total = slots.stream().mapToInt(EvaluateSlot::minutes).sum();
        String title = block.sections() != null && !block.sections().isEmpty() && block.sections().get(0).title() != null
                ? block.sections().get(0).title() : "Check Understanding";
        List<String> methods = slots.stream().map(EvaluateSlot::method).distinct().collect(Collectors.toList());
        return new ActivityBlockDto(block.blockId(), block.phase(), block.phaseLabel(), block.goalTag(),
                block.objective(), block.description(), methods, block.materials(),
                List.of(new ActivitySectionDto(title, total, steps, List.of(), List.of())), total);
    }

    /** Splits the newline-separated materials string sent by the client into clean entries. */
    static List<String> parseMaterials(String availableMaterials) {
        if (availableMaterials == null || availableMaterials.isBlank()) return List.of();
        return Arrays.stream(availableMaterials.split("\\R"))
                .map(String::trim)
                .filter(m -> !m.isEmpty())
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * Drops any method or material the LLM returned that the user did not select,
     * so the initial timetable only shows the user's own choices.
     * Administrative and non-instructional phases (ARRIVE, BREAK, BUFFER, SUMMARY) never have activities.
     * A null {@code selectedActivities} means activities are unrestricted.
     */
    static ActivityBlockDto restrictToSelections(ActivityBlockDto block, List<String> selectedActivities, List<String> materials) {
        if (block == null) return null;
        boolean noActivities = isNoActivityPhase(block.phase());
        List<ActivitySectionDto> sections = block.sections() == null ? null : block.sections().stream()
                .map(s -> new ActivitySectionDto(s.title(), s.duration(), s.steps(),
                        noActivities ? List.of() : (selectedActivities == null ? s.methods() : keepSelected(s.methods(), selectedActivities)),
                        keepSelected(s.materials(), materials)))
                .collect(Collectors.toList());
        return new ActivityBlockDto(block.blockId(), block.phase(), block.phaseLabel(), block.goalTag(),
                block.objective(), block.description(),
                noActivities ? List.of() : (selectedActivities == null ? block.methods() : keepSelected(block.methods(), selectedActivities)),
                keepSelected(block.materials(), materials),
                sections, block.duration());
    }

    static boolean isNoActivityPhase(String phase) {
        if (phase == null) return false;
        String p = phase.trim().toUpperCase();
        return p.equals("ARRIVE") || p.equals("BREAK") || p.equals("BUFFER") || p.equals("SUMMARY");
    }

    private static List<String> keepSelected(List<String> values, List<String> allowed) {
        if (values == null) return null;
        return values.stream()
                .map(v -> matchSelection(v, allowed))
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    /** Returns the user's own spelling of {@code value} if it is one of {@code allowed} (case-insensitive), else null. */
    private static String matchSelection(String value, List<String> allowed) {
        if (value == null || allowed == null) return null;
        String v = value.trim();
        return allowed.stream().filter(a -> a != null && a.trim().equalsIgnoreCase(v)).findFirst().orElse(null);
    }

    /** The taxonomy best-fit activity for a learning cycle block's goal, or null for any other block. */
    static String learningCycleActivity(SkeletonBlockDto block, List<LearningGoalPlanDto> goals, List<String> selectedActivities) {
        if (!"LEARNING_CYCLE".equalsIgnoreCase(block.phase()) || goals == null) return null;
        int idx = block.lgIndex() - 1;
        if (idx < 0 || idx >= goals.size()) return null;
        return ActivityRecommender.recommend(goals.get(idx), selectedActivities);
    }

    /**
     * The rules for one learning cycle: the goal it teaches (one block = one goal), what the lecturer
     * explains and demonstrates, and the one activity participants do, with what that activity is.
     */
    static String buildLearningCycleRules(int goalNumber, LearningGoalPlanDto goal, String activity) {
        var sb = new StringBuilder();
        if (goal != null) {
            sb.append("THIS BLOCK TEACHES Goal ").append(goalNumber).append(": \"").append(goal.goal()).append("\"");
            if (goal.bloomLevel() != null && !goal.bloomLevel().isBlank()) sb.append(" [Bloom's Level: ").append(goal.bloomLevel()).append("]");
            sb.append(".\nEverything in this block serves this one goal; do not teach the other goals here.\n");
            sb.append("- \"You explain\": the lecturer explains the content this goal needs");
            if (goal.prerequisites() != null && !goal.prerequisites().isEmpty()) {
                sb.append(" (").append(String.join("; ", goal.prerequisites())).append(")");
            }
            List<String> subSkills = subSkillsInOrder(goal);
            if (!subSkills.isEmpty()) {
                sb.append(", covering these sub-skills in this order: ").append(String.join("; ", subSkills));
            }
            sb.append(", and demonstrates on one concrete example from the topic how to do what the goal asks for. ")
                    .append("The demonstration is about the goal's subject, never about the activity format.\n");
            sb.append("- Participant section(s): participants do what the goal asks for themselves, on the goal's subject, and produce a concrete result.\n");
        }
        if (activity != null) {
            sb.append("REQUIRED ACTIVITY FOR THIS BLOCK: \"").append(activity).append("\".\n");
            String description = ActivityRecommender.describe(activity);
            if (description != null) sb.append("How it works: ").append(description).append("\n");
            sb.append("It is the best fit for this learning goal's Bloom's/SOLO level among the user's activities. ")
                    .append("The participant section MUST be built around this activity, no other activity type may appear in the steps ")
                    .append("(no poll, quiz or clicker question unless it is this activity, and then only as its own step in the participant section), ")
                    .append("and the 'methods' array MUST be exactly [\"").append(activity).append("\"].\n");
        } else {
            sb.append("Use at most ONE activity, only in the participant section, and none in the \"You explain\" section.\n");
        }
        return sb.toString();
    }

    // ── Clean-up of a generated learning cycle ───────────────────────────────

    private static final Pattern STEP_MINUTES = Pattern.compile("^\\s*(\\d+)\\s*(?:minutes?|mins?|m)\\b[\\s—:-]*(.*)$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern POLL = Pattern.compile(
            "\\b(?:polls?|polling|clickers?|quiz(?:zes)?|vot(?:e|es|ing)|mentimeter|kahoot|tweedback|show of hands)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXPLAIN_TITLE = Pattern.compile("explain|inform|lecture|instructor|input|present", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRACTICE_TITLE = Pattern.compile("practi[cs]e|participant|activity|process|task|exercise", Pattern.CASE_INSENSITIVE);

    /** The lecturer's section of a learning cycle: titled like "You explain", or the first of several sections. */
    static boolean isExplainSection(ActivitySectionDto section, int index, int count) {
        String title = section.title() == null ? "" : section.title();
        if (PRACTICE_TITLE.matcher(title).find()) return false;
        if (EXPLAIN_TITLE.matcher(title).find()) return true;
        return count >= 2 && index == 0;
    }

    /**
     * Keeps a learning cycle's explain part free of activities: the explain sections get no methods,
     * and a poll or quiz step the model put there leaves it. When the poll is the block's activity it
     * moves, with its minutes, to the start of the participant section as a step of its own; otherwise
     * it is dropped and its minutes go to a neighbouring explain step.
     */
    static ActivityBlockDto separateExplainFromActivity(ActivityBlockDto block, String activity) {
        if (block == null || block.sections() == null || block.sections().isEmpty()) return block;
        List<ActivitySectionDto> sections = block.sections();
        int count = sections.size();
        int practiceIndex = -1;
        for (int i = 0; i < count; i++) {
            if (!isExplainSection(sections.get(i), i, count)) { practiceIndex = i; break; }
        }
        boolean moveToPractice = activity != null && POLL.matcher(activity).find() && practiceIndex >= 0;

        List<String> moved = new ArrayList<>();
        int movedMinutes = 0;
        List<ActivitySectionDto> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            var s = sections.get(i);
            if (!isExplainSection(s, i, count)) { result.add(s); continue; }
            List<String> original = s.steps() == null ? List.of() : s.steps();
            List<String> steps = new ArrayList<>();
            int sectionMoved = 0;
            int pendingMinutes = 0; // minutes of dropped steps before the first kept step
            for (String step : original) {
                if (!POLL.matcher(step).find()) {
                    if (pendingMinutes > 0) { step = withMinutes(step, stepMinutes(step) + pendingMinutes); pendingMinutes = 0; }
                    steps.add(step);
                    continue;
                }
                int minutes = stepMinutes(step);
                if (moveToPractice) {
                    moved.add(step);
                    sectionMoved += minutes;
                } else if (!steps.isEmpty()) {
                    String previous = steps.remove(steps.size() - 1);
                    steps.add(withMinutes(previous, stepMinutes(previous) + minutes));
                } else {
                    pendingMinutes += minutes;
                }
            }
            if (!moveToPractice && steps.isEmpty() && !original.isEmpty()) {
                // Nothing but a poll to explain: keep the steps rather than leave the section empty
                steps = new ArrayList<>(original);
            }
            movedMinutes += sectionMoved;
            result.add(new ActivitySectionDto(s.title(), Math.max(0, s.duration() - sectionMoved), steps, List.of(), s.materials()));
        }
        if (!moved.isEmpty()) {
            var p = result.get(practiceIndex);
            List<String> steps = new ArrayList<>(moved);
            if (p.steps() != null) steps.addAll(p.steps());
            result.set(practiceIndex, new ActivitySectionDto(p.title(), p.duration() + movedMinutes, steps, p.methods(), p.materials()));
        }
        return new ActivityBlockDto(block.blockId(), block.phase(), block.phaseLabel(), block.goalTag(),
                block.objective(), block.description(), block.methods(), block.materials(),
                result, block.duration(), block.learningGoal(), block.lgIndex());
    }

    /** The minutes of a step like "5 min - …", 0 without a time. */
    static int stepMinutes(String step) {
        var m = STEP_MINUTES.matcher(step == null ? "" : step);
        return m.matches() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static String withMinutes(String step, int minutes) {
        var m = STEP_MINUTES.matcher(step);
        String text = m.matches() ? m.group(2) : step.trim();
        return minutes + " min - " + text;
    }

    private static ActivityBlockDto withGoalTag(ActivityBlockDto block, String goalTag) {
        return new ActivityBlockDto(block.blockId(), block.phase(), block.phaseLabel(), goalTag,
                block.objective(), block.description(), block.methods(), block.materials(),
                block.sections(), block.duration(), block.learningGoal(), block.lgIndex());
    }

    private static final String EQUIPMENT =
            "(?:projector|beamer|projection\\s+screen|whiteboard|blackboard|chalkboard|flip\\s?-?chart|smart\\s?board|overhead\\s+projector|document\\s+camera)";
    /** "using the projector", "on the whiteboard", "(projector)": how something is shown, not what happens. */
    private static final Pattern EQUIPMENT_PHRASE = Pattern.compile(
            "\\s*,?\\s*\\b(?:using|with|via|on|onto|at|in\\s+front\\s+of)\\s+(?:the\\s+|a\\s+|an\\s+)?" + EQUIPMENT + "\\b"
                    + "|\\s*\\((?:on\\s+|via\\s+|using\\s+)?(?:the\\s+)?" + EQUIPMENT + "\\)",
            Pattern.CASE_INSENSITIVE);

    /** Removes mentions of presentation equipment from a step; the materials list says what is needed. */
    static String stripEquipment(String step) {
        if (step == null) return null;
        String cleaned = EQUIPMENT_PHRASE.matcher(step).replaceAll("");
        return cleaned.replaceAll("\\s+([.,;:!?])", "$1").replaceAll("\\s{2,}", " ").trim();
    }

    /** The block with equipment mentions removed from every step. */
    static ActivityBlockDto withoutEquipmentMentions(ActivityBlockDto block) {
        if (block == null || block.sections() == null) return block;
        List<ActivitySectionDto> sections = block.sections().stream()
                .map(s -> new ActivitySectionDto(s.title(), s.duration(),
                        s.steps() == null ? null : s.steps().stream().map(GenerateTimetableUseCase::stripEquipment).collect(Collectors.toList()),
                        s.methods(), s.materials()))
                .collect(Collectors.toList());
        return new ActivityBlockDto(block.blockId(), block.phase(), block.phaseLabel(), block.goalTag(),
                block.objective(), block.description(), block.methods(), block.materials(),
                sections, block.duration(), block.learningGoal(), block.lgIndex());
    }

    /** Forces a block's methods to the one required activity, wherever the LLM put them. */
    static ActivityBlockDto withSingleMethod(ActivityBlockDto block, String activity) {
        if (block == null) return null;
        List<ActivitySectionDto> sections = null;
        if (block.sections() != null) {
            sections = new ArrayList<>();
            int count = block.sections().size();
            for (int i = 0; i < count; i++) {
                var s = block.sections().get(i);
                // The activity belongs to the participants' part, never to the explain part
                List<String> methods = isExplainSection(s, i, count) ? List.of()
                        : (s.methods() == null || s.methods().isEmpty() ? s.methods() : List.of(activity));
                sections.add(new ActivitySectionDto(s.title(), s.duration(), s.steps(), methods, s.materials()));
            }
        }
        return new ActivityBlockDto(block.blockId(), block.phase(), block.phaseLabel(), block.goalTag(),
                block.objective(), block.description(), List.of(activity), block.materials(),
                sections, block.duration(), block.learningGoal(), block.lgIndex());
    }
}
