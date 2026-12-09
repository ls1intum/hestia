package de.tum.cit.hestia.teaching.usecase;

import de.tum.cit.hestia.teaching.dto.LearningGoalPlanDto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Picks the best-fit activity for a learning goal from its Bloom's and SOLO levels, and holds the
 * activity catalogue the generation prompts describe the activities with.
 *
 * <p>The best-fit activities of both levels are combined, Bloom's first, each list in order of
 * preference. If the user selected activities, only those count: when none of the best-fit
 * activities for the goal's level is selected, the search moves down one level in both
 * taxonomies at a time until a selected activity is found. If the user selected nothing,
 * the first best-fit activity is used directly.
 *
 * <p>Learning cycles use {@link #recommend} (activities to practise with); the Check Understanding
 * block uses {@link #recommendCheck}, which only considers activities that work as a short
 * formative check, never practice formats such as Hands-on Practice.
 *
 * <p>Keep in sync with {@code client/src/lib/activity-taxonomy.ts}.
 */
public final class ActivityRecommender {

    /** The fallback check when none of the user's activities works as a check: a short question, no equipment. */
    public static final String QUICK_CHECK = "Quick Check";

    /** Bloom's levels from lowest to highest, each with its best-fit activities in order of preference. */
    private static final List<List<String>> BLOOM = List.of(
            List.of("Quiz / Polls"),                                              // Remember
            List.of("Q&A Session", "Think-Pair-Share", "Concept Mapping"),        // Understand
            List.of("Worked Problem", "Hands-on Practice"),                       // Apply
            List.of("Case Study", "Group Discussion", "Concept Mapping"),         // Analyze
            List.of("Debate", "Peer Review"),                                     // Evaluate
            List.of("Design Sprint / Prototype Challenge", "Role Play")           // Create
    );
    private static final List<String> BLOOM_NAMES = List.of("remember", "understand", "apply", "analyze", "evaluate", "create");

    /** SOLO levels from lowest to highest. */
    private static final List<List<String>> SOLO = List.of(
            List.of("Quiz / Polls"),                                                             // Unistructural
            List.of("Q&A Session", "Brainstorming", "Worked Problem"),                           // Multistructural
            List.of("Concept Mapping", "Think-Pair-Share", "Group Discussion", "Case Study"),     // Relational
            List.of("Design Sprint / Prototype Challenge", "Debate", "Role Play", "Peer Review")  // Extended abstract
    );
    private static final List<String> SOLO_NAMES = List.of("unistructural", "multistructural", "relational", "extendedabstract");

    /** Formative checks per Bloom's level: short, with an answer that can be checked on the spot. */
    private static final List<List<String>> CHECK_BLOOM = List.of(
            List.of("Quiz / Polls", QUICK_CHECK, "Q&A Session"),                  // Remember
            List.of("Think-Pair-Share", QUICK_CHECK, "Quiz / Polls"),             // Understand
            List.of("Worked Problem", QUICK_CHECK, "Quiz / Polls"),               // Apply
            List.of("Think-Pair-Share", "Concept Mapping", QUICK_CHECK),          // Analyze
            List.of("Peer Review", "Think-Pair-Share", QUICK_CHECK),              // Evaluate
            List.of("Peer Review", "Think-Pair-Share", QUICK_CHECK)               // Create
    );

    /** Formative checks per SOLO level. */
    private static final List<List<String>> CHECK_SOLO = List.of(
            List.of("Quiz / Polls", QUICK_CHECK),                                 // Unistructural
            List.of(QUICK_CHECK, "Quiz / Polls", "Worked Problem"),               // Multistructural
            List.of("Think-Pair-Share", "Concept Mapping", QUICK_CHECK),          // Relational
            List.of("Peer Review", "Think-Pair-Share", QUICK_CHECK)               // Extended abstract
    );

    /** Activities that work as a formative check, in order of preference when the goal's level gives no match. */
    private static final List<String> CHECK_FORMATS = List.of(
            QUICK_CHECK, "Quiz / Polls", "Think-Pair-Share", "Worked Problem", "Q&A Session", "Peer Review", "Concept Mapping");

    /** Other names users type for a catalogue activity, mapped to its catalogue name. */
    private static final Map<String, String> ALIASES = Map.of(
            "conceptmap", "Concept Mapping",
            "conceptmaps", "Concept Mapping",
            "quiz", "Quiz / Polls",
            "poll", "Quiz / Polls",
            "polls", "Quiz / Polls",
            "quickpoll", "Quiz / Polls",
            "thinkpairshare", "Think-Pair-Share",
            "quickcheck", QUICK_CHECK);

    /**
     * What participants do in each catalogue activity, given to the model so it builds the steps
     * from the activity's real procedure. Keep in sync with {@code ACTIVITY_GROUPS} in
     * {@code client/src/lib/constants.ts}.
     */
    private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();
    static {
        DESCRIPTIONS.put("Quiz / Polls", "Participants answer one or more short closed questions (multiple choice, true/false) individually; the answers are counted and the correct one is discussed. Best for Remember / Unistructural goals and quick checks.");
        DESCRIPTIONS.put(QUICK_CHECK, "A short formative check without equipment: each participant answers one short question on their own (writes down the answer, explains it to a neighbour in one minute, or does a quick self-test), then the correct answer is revealed. Used to check understanding, never to practise.");
        DESCRIPTIONS.put("Hands-on Practice", "Participants apply a method or tool themselves on a concrete task and produce a result (a solved task, a rewritten text, a working piece). Best for Apply goals. It is practice, not a check.");
        DESCRIPTIONS.put("Concept Mapping", "Each participant (or pair) draws a concept map of the topic: the key concepts as nodes, connected by arrows labelled with their relation (e.g. 'is part of', 'leads to', 'is assessed by'), then compares or explains the map. Best for Understand / Analyze goals and Relational SOLO thinking, where the point is how ideas connect.");
        DESCRIPTIONS.put("Worked Problem", "Participants solve a problem that has a known correct path, step by step, then compare with the solution. Best for Apply / Multistructural goals before open-ended practice.");
        DESCRIPTIONS.put("Think-Pair-Share", "Participants first think about one question alone, then discuss their answer with a neighbour, then some pairs share with the room. Best for Understand / Analyze goals and Relational thinking.");
        DESCRIPTIONS.put("Peer Review", "Participants swap their work and give each other feedback against given criteria (one strength, one improvement). Best for Evaluate goals.");
        DESCRIPTIONS.put("Role Play", "Participants act out defined roles in a realistic scenario to practise a skill or perspective. Best for Create / Extended abstract goals.");
        DESCRIPTIONS.put("Case Study", "Small groups analyse a realistic case with guiding questions and draw conclusions. Best for Analyze goals.");
        DESCRIPTIONS.put("Brainstorming", "Small groups collect as many ideas on one question as possible without judging them, then cluster them. Best for Multistructural goals.");
        DESCRIPTIONS.put("Design Sprint / Prototype Challenge", "Groups build a small artifact (a plan, an outline, a mockup) in a time box and present it. Best for Create goals.");
        DESCRIPTIONS.put("Group Discussion", "The group discusses one focused question and collects arguments or examples. Best for Analyze goals.");
        DESCRIPTIONS.put("Q&A Session", "Participants ask questions about the topic and get direct answers. Best for Understand goals.");
        DESCRIPTIONS.put("Debate", "Two sides argue for competing positions with evidence, then weigh them. Best for Evaluate goals.");
    }

    private ActivityRecommender() {}

    /**
     * Returns the activity to use for {@code goal}, or null when the goal has no recognised
     * level and no fallback applies (the caller then keeps its previous behaviour).
     */
    public static String recommend(LearningGoalPlanDto goal, List<String> selectedActivities) {
        if (goal == null) return null;
        return recommend(goal.bloomLevel(), goal.soloLevel(), selectedActivities);
    }

    public static String recommend(String bloomLevel, String soloLevel, List<String> selectedActivities) {
        return pick(BLOOM, SOLO, bloomLevel, soloLevel, selectedActivities);
    }

    /**
     * The activity that checks {@code goal} in the Check Understanding block: a formative check that
     * fits the goal's level among the user's activities, else any selected activity that works as a
     * check, else {@link #QUICK_CHECK}. Never null.
     */
    public static String recommendCheck(LearningGoalPlanDto goal, List<String> selectedActivities) {
        return recommendCheck(goal == null ? null : goal.bloomLevel(), goal == null ? null : goal.soloLevel(), selectedActivities);
    }

    public static String recommendCheck(String bloomLevel, String soloLevel, List<String> selectedActivities) {
        String fit = pick(CHECK_BLOOM, CHECK_SOLO, bloomLevel, soloLevel, selectedActivities);
        if (fit != null) return fit;
        List<String> selected = selectedActivities != null ? selectedActivities : List.of();
        for (String format : CHECK_FORMATS) {
            String match = matchSelected(format, selected);
            if (match != null) return match;
        }
        return QUICK_CHECK;
    }

    /** True for activities that work as a formative check (not practice formats like Hands-on Practice). */
    public static boolean isCheckFormat(String activity) {
        if (activity == null) return false;
        String key = canonicalKey(activity);
        return CHECK_FORMATS.stream().anyMatch(f -> canonicalKey(f).equals(key));
    }

    /** What participants do in the activity, or null for a custom activity that is not in the catalogue. */
    public static String describe(String activity) {
        if (activity == null) return null;
        String key = canonicalKey(activity);
        return DESCRIPTIONS.entrySet().stream()
                .filter(e -> canonicalKey(e.getKey()).equals(key))
                .map(Map.Entry::getValue)
                .findFirst().orElse(null);
    }

    private static String pick(List<List<String>> bloomTable, List<List<String>> soloTable,
                               String bloomLevel, String soloLevel, List<String> selectedActivities) {
        int bloom = levelIndex(bloomLevel, BLOOM_NAMES);
        int solo = levelIndex(soloLevel, SOLO_NAMES);
        if (bloom < 0 && solo < 0) return null;

        List<String> selected = selectedActivities != null ? selectedActivities : List.of();
        if (selected.isEmpty()) {
            return candidates(bloomTable, soloTable, bloom, solo).get(0);
        }

        // Step down both taxonomies together until one of the user's activities fits
        for (int step = 0; bloom - step >= 0 || solo - step >= 0; step++) {
            for (String candidate : candidates(bloomTable, soloTable, bloom - step, solo - step)) {
                String match = matchSelected(candidate, selected);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static List<String> candidates(List<List<String>> bloomTable, List<List<String>> soloTable, int bloom, int solo) {
        Set<String> result = new LinkedHashSet<>();
        if (bloom >= 0) result.addAll(bloomTable.get(bloom));
        if (solo >= 0) result.addAll(soloTable.get(solo));
        return new ArrayList<>(result);
    }

    /** Maps "EXTENDED_ABSTRACT", "Extended abstract", "analyse" etc. to the level index, or -1. */
    static int levelIndex(String level, List<String> names) {
        if (level == null) return -1;
        String key = level.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "").replace("analyse", "analyze");
        for (int i = 0; i < names.size(); i++) {
            if (key.contains(names.get(i))) return i;
        }
        return -1;
    }

    /** The bloom index of a level (0 = Remember … 5 = Create), or -1 when unknown. */
    static int bloomIndex(String level) {
        return levelIndex(level, BLOOM_NAMES);
    }

    /** The SOLO index of a level (0 = Unistructural … 3 = Extended abstract), or -1 when unknown. */
    static int soloIndex(String level) {
        return levelIndex(level, SOLO_NAMES);
    }

    /** The user's spelling of {@code candidate} among the selected activities (aliases count), or null. */
    private static String matchSelected(String candidate, List<String> selected) {
        String key = canonicalKey(candidate);
        return selected.stream().filter(s -> s != null && canonicalKey(s).equals(key)).findFirst().orElse(null);
    }

    /** Letters only, lower case, with aliases ("Concept Map") resolved to their catalogue name. */
    static String canonicalKey(String activity) {
        String key = normalise(activity);
        String canonical = ALIASES.get(key);
        return canonical != null ? normalise(canonical) : key;
    }

    private static String normalise(String activity) {
        return activity.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }
}
