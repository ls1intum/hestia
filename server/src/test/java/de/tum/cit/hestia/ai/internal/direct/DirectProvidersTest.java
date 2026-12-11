package de.tum.cit.hestia.ai.internal.direct;

import de.tum.cit.hestia.ai.AiExceptions;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static de.tum.cit.hestia.ai.Provider.ANTHROPIC;
import static de.tum.cit.hestia.ai.Provider.GEMINI;
import static de.tum.cit.hestia.ai.Provider.LOGOS;
import static de.tum.cit.hestia.ai.Provider.OPENAI;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DirectProvidersTest {

    @Test
    void openAiProviderRequiresOpenAiApiKey() {
        DirectProviders factory = new DirectProviders();
        ReflectionTestUtils.setField(factory, "openaiBaseUrl", "https://openai.example.test/v1");

        assertThatThrownBy(() -> factory.build(OPENAI, "gpt-5.5"))
            .isInstanceOf(AiExceptions.ProviderException.class)
            .hasMessageContaining("OPENAI_API_KEY");
    }

    @Test
    void anthropicProviderRequiresAnthropicApiKey() {
        DirectProviders factory = new DirectProviders();
        ReflectionTestUtils.setField(factory, "anthropicBaseUrl", "https://anthropic.example.test");

        assertThatThrownBy(() -> factory.build(ANTHROPIC, "claude-opus-4-8"))
            .isInstanceOf(AiExceptions.ProviderException.class)
            .hasMessageContaining("ANTHROPIC_API_KEY");
    }

    @Test
    void configuredOnlyWithKey() {
        DirectProviders factory = new DirectProviders();
        assertThat(factory.isConfigured(OPENAI)).isFalse();
        ReflectionTestUtils.setField(factory, "openaiApiKey", "sk-test");
        assertThat(factory.isConfigured(OPENAI)).isTrue();
    }

    @Test
    void routedModelGoesThroughLogosEvenWithADirectKey() {
        DirectProviders factory = withLogos("openai:gpt-5.5=eu/gpt-5.5, anthropic:claude-opus-4-8=eu/claude-opus-4-8");
        ReflectionTestUtils.setField(factory, "openaiApiKey", "sk-test");
        ReflectionTestUtils.setField(factory, "openaiBaseUrl", "https://openai.example.test/v1");

        assertThat(factory.build(OPENAI, "gpt-5.5")).isInstanceOf(LogosRelayProvider.class)
            .extracting(DirectProvider::name).isEqualTo("openai");
        assertThat(factory.build(ANTHROPIC, "claude-opus-4-8")).isInstanceOf(LogosRelayProvider.class);
        assertThat(factory.build(OPENAI, "gpt-4.1")).isInstanceOf(OpenAiResponsesProvider.class);
    }

    @Test
    void aRouteMakesItsProviderAvailableWithoutADirectKey() {
        DirectProviders factory = withLogos("anthropic:claude-opus-4-8=eu/claude-opus-4-8");

        assertThat(factory.isConfigured(ANTHROPIC)).isTrue();
        assertThat(factory.isConfigured(OPENAI)).isFalse();
        assertThat(factory.isConfigured(GEMINI)).isFalse();
    }

    @Test
    void routedModelNeedsTheLogosKey() {
        DirectProviders factory = withLogos("openai:gpt-5.5=eu/gpt-5.5");
        ReflectionTestUtils.setField(factory, "logosApiKey", "");

        assertThatThrownBy(() -> factory.build(OPENAI, "gpt-5.5"))
            .isInstanceOf(AiExceptions.ProviderException.class)
            .hasMessageContaining("LOGOS_API_KEY");
    }

    @Test
    void aLogosModelWithAToolGoesToLogosChatCompletions() {
        DirectProviders factory = withLogos("");

        assertThat(factory.build(LOGOS, "Qwen/Qwen3.8-27B")).isInstanceOf(LogosRelayProvider.class)
            .extracting(DirectProvider::name).isEqualTo("logos");
        assertThat(factory.isConfigured(LOGOS)).isFalse();
    }

    @Test
    void aLogosModelGetsTheRequestsOrTheDefaultTemperatureAndAnExternalOneNone() {
        DirectProviders factory = withLogos("");
        ReflectionTestUtils.setField(factory, "logosDefaultTemperature", 0.0);
        de.tum.cit.hestia.ai.LlmRequest request = de.tum.cit.hestia.ai.LlmRequest.of("assessment", "exam-solution", "q");

        assertThat(factory.temperature(request.withModel(de.tum.cit.hestia.ai.ModelRef.logos("Qwen/Qwen4-35B-A3B"))))
            .isEqualTo(0.0);
        assertThat(factory.temperature(request.withModel(de.tum.cit.hestia.ai.ModelRef.logos("Qwen/Qwen4-35B-A3B"))
            .withTemperature(0.3))).isEqualTo(0.3);
        assertThat(factory.temperature(request.withModel(de.tum.cit.hestia.ai.ModelRef.of(OPENAI, "gpt-5.5"))
            .withTemperature(0.0))).isNull();
    }

    @Test
    void aLogosModelNeedsTheLogosKey() {
        DirectProviders factory = withLogos("");
        ReflectionTestUtils.setField(factory, "logosApiKey", "");

        assertThatThrownBy(() -> factory.build(LOGOS, "openai/gpt-oss-120b"))
            .isInstanceOf(AiExceptions.ProviderException.class)
            .hasMessageContaining("LOGOS_API_KEY");
    }

    private static DirectProviders withLogos(String routes) {
        DirectProviders factory = new DirectProviders();
        ReflectionTestUtils.setField(factory, "logosBaseUrl", "https://logos.example.test");
        ReflectionTestUtils.setField(factory, "logosApiKey", "logos-test");
        ReflectionTestUtils.setField(factory, "logosCompletionsPath", "/v1/chat/completions");
        ReflectionTestUtils.setField(factory, "logosRoutes", routes);
        return factory;
    }
}
