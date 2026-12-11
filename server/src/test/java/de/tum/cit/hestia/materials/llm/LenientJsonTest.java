package de.tum.cit.hestia.materials.llm;

import static org.assertj.core.api.Assertions.assertThat;

import de.tum.cit.hestia.materials.taxonomy.BloomLevel;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;

class LenientJsonTest {

    record Outcome(String text) {
    }

    @Test
    void readsLatexBackslashesModelsLeaveUnescaped() {
        // Real failure mode: a model writing inline maths emits \( inside the JSON string,
        // which the strict parser rejects — losing every outcome in the reply, not just this one.
        List<Outcome> outcomes = LenientJson.converter(new ParameterizedTypeReference<List<Outcome>>() {})
                .convert("[{\"text\": \"Wende \\(x^2\\) an\"}, {\"text\": \"Zweites Ergebnis\"}]");

        assertThat(outcomes).extracting(Outcome::text)
                .containsExactly("Wende (x^2) an", "Zweites Ergebnis");
    }

    @Test
    void keepsProperlyEscapedBackslashes() {
        Outcome outcome = LenientJson.converter(Outcome.class)
                .convert("{\"text\": \"Erkläre \\\\frac{a}{b}\"}");

        assertThat(outcome.text()).isEqualTo("Erkläre \\frac{a}{b}");
    }

    @Test
    void ignoresUnknownPropertiesLikeSpringAisOwnConverter() {
        Outcome outcome = LenientJson.converter(Outcome.class)
                .convert("{\"text\": \"Ergebnis\", \"unexpected\": 1}");

        assertThat(outcome.text()).isEqualTo("Ergebnis");
    }

    /**
     * Real failure mode: asked to describe a batch of one page as a JSON array, the vision model
     * answered with the bare object. Binding to a list rejected it, so the page never got a
     * description.
     */
    @Test
    void readsABareObjectWhereAListWasAskedFor() {
        List<Outcome> outcomes = LenientJson.converter(new ParameterizedTypeReference<List<Outcome>>() {})
                .convert("{\"text\": \"Einziges Ergebnis\"}");

        assertThat(outcomes).extracting(Outcome::text).containsExactly("Einziges Ergebnis");
    }

    record Cited(String text, Integer sourceFigure) {
    }

    /**
     * Real failure mode: a model emitted "sourceFigure" twice inside one knowledge item. Binding a
     * record through its canonical constructor cannot take a creator property twice, so the whole
     * session failed to parse, left nothing to salvage, and aborted the course run.
     */
    @Test
    void collapsesAKeyTheModelWroteTwiceInTheSameObject() {
        Cited cited = LenientJson.converter(Cited.class)
                .convert("{\"text\": \"Ergebnis\", \"sourceFigure\": 0, \"sourceFigure\": 0}");

        assertThat(cited.text()).isEqualTo("Ergebnis");
        assertThat(cited.sourceFigure()).isZero();
    }

    /** With two different values the later one wins, as a plain JSON reader would resolve it. */
    @Test
    void keepsTheLastValueOfARepeatedKey() {
        Cited cited = LenientJson.converter(Cited.class)
                .convert("{\"text\": \"Ergebnis\", \"sourceFigure\": 1, \"sourceFigure\": 2}");

        assertThat(cited.sourceFigure()).isEqualTo(2);
    }

    /** Collapsing runs on a tree, so a duplicate nested inside a list element is handled too. */
    @Test
    void collapsesARepeatedKeyInsideANestedObject() {
        record Parent(String text, List<Cited> knowledge) {
        }

        Parent parent = LenientJson.converter(Parent.class)
                .convert("{\"text\": \"Oberziel\", \"knowledge\": "
                        + "[{\"text\": \"Detail\", \"sourceFigure\": 0, \"sourceFigure\": 0}]}");

        assertThat(parent.knowledge()).singleElement()
                .satisfies(child -> assertThat(child.sourceFigure()).isZero());
    }

    /** Text that is not JSON at all still fails in the converter, not in the cleaner. */
    @Test
    void leavesTextThatIsNotJsonToTheConverter() {
        assertThat(LenientJson.collapseDuplicateKeys("not json at all"))
                .isEqualTo("not json at all");
    }

    /**
     * A model that invents an enum value must not take the whole reply with it.
     *
     * <p>Measured on a real run: one knowledge item came back with {@code "bloom": "IDENTIFYING"} —
     * the verb, where the enum name belongs — and Jackson rejected the entire session, aborting a
     * nineteen-lecture course. Reading it as null lets the extraction validator fail that one
     * outcome and salvage the rest.
     */
    @Test
    void readsAnInventedEnumValueAsNullInsteadOfFailingTheReply() {
        record Levelled(String text, BloomLevel bloom) {
        }

        Levelled invented = LenientJson.converter(Levelled.class)
                .convert("{\"text\": \"Identifying trees\", \"bloom\": \"IDENTIFYING\"}");
        Levelled valid = LenientJson.converter(Levelled.class)
                .convert("{\"text\": \"Applying trees\", \"bloom\": \"APPLY\"}");

        assertThat(invented.text()).isEqualTo("Identifying trees");
        assertThat(invented.bloom()).isNull();
        assertThat(valid.bloom()).isEqualTo(BloomLevel.APPLY);
    }

    /** The markdown fences Spring AI's own default chain strips are still stripped. */
    @Test
    void stillStripsMarkdownFences() {
        Outcome outcome = LenientJson.converter(Outcome.class)
                .convert("```json\n{\"text\": \"Ergebnis\"}\n```");

        assertThat(outcome.text()).isEqualTo("Ergebnis");
    }

    record Counted(String text, int count) {
    }

    @Test
    void readsAMissingOrNullNumberAsZero() {
        // Jackson 3 rejects a null or missing primitive by default; one such field lost the whole reply.
        List<Counted> counted = LenientJson.converter(new ParameterizedTypeReference<List<Counted>>() {})
                .convert("[{\"text\": \"ohne\"}, {\"text\": \"null\", \"count\": null}, {\"text\": \"drei\", \"count\": 3}]");

        assertThat(counted).extracting(Counted::count).containsExactly(0, 0, 3);
    }

    @Test
    void ignoresTextAfterTheJson() {
        // Models sometimes add a sentence after the JSON; Jackson 3 would fail on the trailing tokens.
        Counted counted = LenientJson.converter(Counted.class)
                .convert("{\"text\": \"Ergebnis\", \"count\": 2}\nIch hoffe, das hilft.");

        assertThat(counted).isEqualTo(new Counted("Ergebnis", 2));
    }
}
