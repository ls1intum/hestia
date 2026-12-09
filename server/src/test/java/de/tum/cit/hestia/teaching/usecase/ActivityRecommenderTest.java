package de.tum.cit.hestia.teaching.usecase;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityRecommenderTest {

    @Test
    void usesFirstBestFitWhenUserSelectedNothing() {
        assertThat(ActivityRecommender.recommend("APPLY", null, List.of())).isEqualTo("Worked Problem");
        assertThat(ActivityRecommender.recommend(null, "EXTENDED_ABSTRACT", null)).isEqualTo("Design Sprint / Prototype Challenge");
    }

    @Test
    void picksSelectedActivityFromEitherTaxonomyAtTheGoalsLevel() {
        // Analyze (Bloom) has no selected activity, Relational (SOLO) has Think-Pair-Share
        assertThat(ActivityRecommender.recommend("Analyze", "Relational", List.of("Quiz / Polls", "Think-Pair-Share")))
                .isEqualTo("Think-Pair-Share");
    }

    @Test
    void movesDownLevelsUntilASelectedActivityFits() {
        // Create -> Evaluate -> Analyze -> Apply: Hands-on Practice is the first selected match
        assertThat(ActivityRecommender.recommend("CREATE", null, List.of("Quiz / Polls", "Hands-on Practice")))
                .isEqualTo("Hands-on Practice");
        assertThat(ActivityRecommender.recommend("Evaluate", null, List.of("quiz / polls"))).isEqualTo("quiz / polls");
    }

    @Test
    void returnsNullWhenNothingFitsOrLevelUnknown() {
        assertThat(ActivityRecommender.recommend("Remember", null, List.of("Debate"))).isNull();
        assertThat(ActivityRecommender.recommend("PRESTRUCTURAL", "", List.of())).isNull();
    }

    @Test
    void recognisesMultistructuralSeparatelyFromUnistructural() {
        assertThat(ActivityRecommender.recommend(null, "MULTISTRUCTURAL", List.of())).isEqualTo("Q&A Session");
        assertThat(ActivityRecommender.recommend(null, "UNISTRUCTURAL", List.of())).isEqualTo("Quiz / Polls");
    }
    @Test
    void conceptMapIsTheCatalogueActivityConceptMapping() {
        // "Concept Map" typed by the user is the catalogue's Concept Mapping, kept in the user's spelling
        assertThat(ActivityRecommender.recommend("Analyze", null, List.of("Quiz / Polls", "Concept Map")))
                .isEqualTo("Concept Map");
        assertThat(ActivityRecommender.describe("Concept Map")).contains("concept map");
        assertThat(ActivityRecommender.describe("Concept Mapping")).isNotBlank();
    }

    @Test
    void createGoalWithConceptMappingSelectedDoesNotFallBackToAPoll() {
        assertThat(ActivityRecommender.recommend("Create", "Extended abstract",
                List.of("Quiz / Polls", "Think-Pair-Share", "Concept Mapping"))).isEqualTo("Concept Mapping");
    }

    @Test
    void checksNeverUsePracticeFormats() {
        // Apply would pick Hands-on Practice for a learning cycle, but a check must be a check
        assertThat(ActivityRecommender.recommend("Apply", null, List.of("Hands-on Practice", "Think-Pair-Share")))
                .isEqualTo("Hands-on Practice");
        assertThat(ActivityRecommender.recommendCheck("Apply", null, List.of("Hands-on Practice", "Think-Pair-Share")))
                .isEqualTo("Think-Pair-Share");
        // Only practice formats selected: a quick check instead of practice
        assertThat(ActivityRecommender.recommendCheck("Apply", null, List.of("Hands-on Practice", "Design Sprint / Prototype Challenge")))
                .isEqualTo(ActivityRecommender.QUICK_CHECK);
        assertThat(ActivityRecommender.recommendCheck(null, null, List.of("Hands-on Practice"))).isEqualTo(ActivityRecommender.QUICK_CHECK);
        assertThat(ActivityRecommender.isCheckFormat("Hands-on Practice")).isFalse();
        assertThat(ActivityRecommender.isCheckFormat("quiz / polls")).isTrue();
    }

    @Test
    void checkUsesAPollOnlyWhenItFitsOrIsSelected() {
        assertThat(ActivityRecommender.recommendCheck("Understand", null, List.of())).isEqualTo("Think-Pair-Share");
        assertThat(ActivityRecommender.recommendCheck("Remember", null, List.of("Think-Pair-Share"))).isEqualTo("Think-Pair-Share");
    }
}
