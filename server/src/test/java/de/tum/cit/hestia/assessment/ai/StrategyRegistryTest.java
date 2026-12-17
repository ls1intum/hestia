package de.tum.cit.hestia.assessment.ai;

import org.junit.jupiter.api.Test;

import static de.tum.cit.hestia.assessment.ai.ParserStrategy.PdfMode.PDF_DIRECT;
import static de.tum.cit.hestia.assessment.ai.ParserStrategy.PdfMode.RASTERIZE;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.ANTHROPIC;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.GEMINI;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.LOGOS;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.OPENAI;
import static de.tum.cit.hestia.assessment.ai.ProviderKind.RETIRED;
import static org.assertj.core.api.Assertions.assertThat;

class StrategyRegistryTest {

    @Test
    void parserCatalogExposesOnlyActiveModelsInDisplayOrder() {
        assertThat(ParserStrategies.DEFAULT_ID).isEqualTo("qwen4-35b-a3b");
        assertThat(ParserStrategies.all())
            .extracting(ParserStrategy::id)
            .containsExactly(
                "qwen4-35b-a3b",
                "qwen3.8-27b",
                "gemini-3.5-flash",
                "claude-opus-4-8",
                "gpt-5.5"
            );
    }

    @Test
    void defaultParserIsTheTumVisionModelOnLogos() {
        ParserStrategy defaultStrategy = ParserStrategies.resolve(ParserStrategies.DEFAULT_ID);
        assertThat(defaultStrategy.providerKind()).isEqualTo(LOGOS);
        assertThat(defaultStrategy.providerModel()).isEqualTo("Qwen/Qwen4-35B-A3B");
        assertThat(defaultStrategy.pdfMode()).isEqualTo(RASTERIZE);
        assertThat(StrategyModels.of(defaultStrategy).external()).isFalse();
    }

    /** A parse on TUM's models must never quietly continue on a commercial provider. */
    @Test
    void aLogosParserHasNoFallback() {
        for (ParserStrategy s : ParserStrategies.all()) {
            if (s.providerKind() == LOGOS) {
                assertThat(ParserStrategies.fallbackFor(s)).as("parser %s", s.id()).isEmpty();
            }
        }
    }

    @Test
    void anExternalParserFallsBackToGptOnADifferentProvider() {
        ParserStrategy gemini = ParserStrategies.resolve("gemini-3.5-flash");
        assertThat(ParserStrategies.fallbackFor(gemini)).get()
            .satisfies(fallback -> {
                assertThat(fallback.id()).isEqualTo(ParserStrategies.FALLBACK_ID).isEqualTo("gpt-5.5");
                // A Gemini outage takes both Gemini variants down, so the fallback must be a different provider.
                assertThat(fallback.providerKind()).isNotEqualTo(gemini.providerKind());
            });
        assertThat(ParserStrategies.fallbackFor(ParserStrategies.resolve("gpt-5.5"))).isEmpty();
    }

    @Test
    void parserStrategiesHaveExpectedNormalModesAndProviders() {
        ParserStrategy geminiFlash35 = ParserStrategies.resolve("gemini-3.5-flash");
        ParserStrategy gemini = ParserStrategies.resolve("gemini-2.5-flash");
        ParserStrategy claude = ParserStrategies.resolve("claude-opus-4-8");
        ParserStrategy gpt = ParserStrategies.resolve("gpt-5.5");
        ParserStrategy qwen = ParserStrategies.resolve("qwen3.6-35b-a3b");
        ParserStrategy mistral = ParserStrategies.resolve("mistral-large-3-675b-instruct-2512");

        assertThat(geminiFlash35.providerKind()).isEqualTo(GEMINI);
        assertThat(geminiFlash35.pdfMode()).isEqualTo(PDF_DIRECT);

        assertThat(gemini.providerKind()).isEqualTo(GEMINI);
        assertThat(gemini.pdfMode()).isEqualTo(PDF_DIRECT);

        assertThat(claude.providerKind()).isEqualTo(ANTHROPIC);
        assertThat(claude.pdfMode()).isEqualTo(PDF_DIRECT);

        assertThat(gpt.providerKind()).isEqualTo(OPENAI);
        assertThat(gpt.pdfMode()).isEqualTo(PDF_DIRECT);

        assertThat(qwen.providerKind()).isEqualTo(RETIRED);
        assertThat(qwen.pdfMode()).isEqualTo(RASTERIZE);

        assertThat(mistral.providerKind()).isEqualTo(RETIRED);
        assertThat(mistral.pdfMode()).isEqualTo(RASTERIZE);
    }

    @Test
    void legacyTextOnlyParserAliasResolvesToBaseMistral() {
        ParserStrategy strategy = ParserStrategies.resolve("mistral-large-3-text");

        assertThat(strategy.id()).isEqualTo("mistral-large-3-675b-instruct-2512");
        assertThat(strategy.providerModel()).isEqualTo("mistral-large-3-675b-instruct-2512");
        assertThat(strategy.pdfMode()).isEqualTo(RASTERIZE);
    }

    @Test
    void solverCatalogExposesActiveModelsInDisplayOrder() {
        assertThat(SolverStrategies.DEFAULT_ID).isEqualTo("qwen4-35b-a3b");
        assertThat(SolverStrategies.all())
            .extracting(SolverStrategy::id)
            .containsExactly(
                "qwen4-35b-a3b",
                "gpt-oss-120b",
                "qwen3.8-27b",
                "gemini-3.5-flash",
                "gpt-5.5",
                "claude-opus-4-8"
            );
    }

    @Test
    void tumSolversRunOnLogos() {
        SolverStrategy gptOss = SolverStrategies.resolve("gpt-oss-120b");
        SolverStrategy qwen = SolverStrategies.resolve("qwen3.8-27b");

        assertThat(gptOss.providerKind()).isEqualTo(LOGOS);
        assertThat(gptOss.providerModel()).isEqualTo("openai/gpt-oss-120b");
        assertThat(gptOss.supportsVision()).isFalse();
        assertThat(gptOss.defaultThinking()).isEqualTo("medium");
        assertThat(qwen.providerKind()).isEqualTo(LOGOS);
        assertThat(qwen.providerModel()).isEqualTo("Qwen/Qwen3.8-27B");
        assertThat(qwen.supportsVision()).isTrue();
        SolverStrategy qwen4 = SolverStrategies.resolve("qwen4-35b-a3b");
        assertThat(qwen4.providerKind()).isEqualTo(LOGOS);
        assertThat(qwen4.providerModel()).isEqualTo("Qwen/Qwen4-35B-A3B");
        assertThat(qwen4.supportsVision()).isTrue();
        assertThat(StrategyModels.of(gptOss).external()).isFalse();
        // The commercial models stay selectable.
        assertThat(StrategyModels.of(SolverStrategies.resolve("gpt-5.5")).external()).isTrue();
    }

    @Test
    void registersExpectedSolverProviders() {
        SolverStrategy geminiFlash35 = SolverStrategies.resolve("gemini-3.5-flash");
        SolverStrategy gemini = SolverStrategies.resolve("gemini-2.5-flash");
        SolverStrategy gpt = SolverStrategies.resolve("gpt-5.5");
        SolverStrategy claude = SolverStrategies.resolve("claude-opus-4-8");
        SolverStrategy mistral = SolverStrategies.resolve("mistral-large-3-675b-instruct-2512");
        SolverStrategy qwen = SolverStrategies.resolve("qwen3.6-35b-a3b");

        assertThat(geminiFlash35.providerKind()).isEqualTo(GEMINI);
        assertThat(geminiFlash35.providerModel()).isEqualTo("gemini-3.5-flash");

        assertThat(gemini.providerKind()).isEqualTo(GEMINI);
        assertThat(gemini.providerModel()).isEqualTo("gemini-2.5-flash");

        assertThat(gpt.providerKind()).isEqualTo(OPENAI);
        assertThat(gpt.providerModel()).isEqualTo("gpt-5.5");

        assertThat(claude.providerKind()).isEqualTo(ANTHROPIC);
        assertThat(claude.providerModel()).isEqualTo("claude-opus-4-8");

        assertThat(mistral.providerKind()).isEqualTo(RETIRED);
        assertThat(mistral.providerModel()).isEqualTo("mistral-large-3-675b-instruct-2512");

        assertThat(qwen.providerKind()).isEqualTo(RETIRED);
        assertThat(qwen.providerModel()).isEqualTo("qwen3.6-35b-a3b");
    }

    @Test
    void legacySolverIdsRemainResolvable() {
        assertThat(SolverStrategies.resolve("gemma-4-31b-it").id()).isEqualTo("gemma-4-31b-it");
        assertThat(SolverStrategies.resolve("qwen3.5-397b-a17b").id()).isEqualTo("qwen3.5-397b-a17b");
    }

    /**
     * Every withdrawn GWDG id must still resolve to itself. An exam or a
     * parse_metrics row that names one keeps its label; resolving to the default
     * instead would silently relabel history as GPT-5.5.
     */
    @Test
    void retiredGwdgIdsResolveToThemselvesRatherThanTheDefault() {
        for (String id : java.util.List.of(
            "qwen3.6-35b-a3b", "mistral-large-3-675b-instruct-2512",
            "gemma-4-31b-it", "qwen3.5-397b-a17b")) {
            SolverStrategy s = SolverStrategies.resolve(id);
            assertThat(s.id()).as("solver %s", id).isEqualTo(id);
            assertThat(s.providerKind()).as("solver %s", id).isEqualTo(RETIRED);
        }
        for (String id : java.util.List.of("qwen3.6-35b-a3b", "mistral-large-3-675b-instruct-2512")) {
            ParserStrategy s = ParserStrategies.resolve(id);
            assertThat(s.id()).as("parser %s", id).isEqualTo(id);
            assertThat(s.providerKind()).as("parser %s", id).isEqualTo(RETIRED);
        }
    }

    @Test
    void noActiveStrategyIsRetired() {
        assertThat(ParserStrategies.all()).allSatisfy(
            s -> assertThat(s.providerKind()).as("parser %s", s.id()).isNotEqualTo(RETIRED));
        assertThat(SolverStrategies.all()).allSatisfy(
            s -> assertThat(s.providerKind()).as("solver %s", s.id()).isNotEqualTo(RETIRED));
    }
}
