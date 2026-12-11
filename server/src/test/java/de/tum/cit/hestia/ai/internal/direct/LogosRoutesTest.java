package de.tum.cit.hestia.ai.internal.direct;

import org.junit.jupiter.api.Test;

import static de.tum.cit.hestia.ai.Provider.ANTHROPIC;
import static de.tum.cit.hestia.ai.Provider.OPENAI;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LogosRoutesTest {

    @Test
    void blankMeansNoRoutes() {
        assertThat(LogosRoutes.parse("")).isEmpty();
        assertThat(LogosRoutes.parse(null)).isEmpty();
    }

    @Test
    void parsesEntriesWithSlashesInTheLogosId() {
        var routes = LogosRoutes.parse(" openai:gpt-5.5 = azure/gpt-5.5 ,ANTHROPIC:claude-opus-4-8=anthropic/claude-opus-4-8,");

        assertThat(routes)
            .containsEntry(LogosRoutes.key(OPENAI, "gpt-5.5"), "azure/gpt-5.5")
            .containsEntry(LogosRoutes.key(ANTHROPIC, "claude-opus-4-8"), "anthropic/claude-opus-4-8")
            .hasSize(2);
    }

    @Test
    void rejectsMalformedEntries() {
        assertThatThrownBy(() -> LogosRoutes.parse("gpt-5.5=azure/gpt-5.5"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LogosRoutes.parse("mistral:large=x"))
            .hasMessageContaining("unknown provider");
        assertThatThrownBy(() -> LogosRoutes.parse("logos:gpt-oss=x"))
            .hasMessageContaining("not an external provider");
        assertThatThrownBy(() -> LogosRoutes.parse("openai:gpt-5.5="))
            .hasMessageContaining("empty model");
    }
}
