package de.tum.cit.hestia.ai.internal.direct;

import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.Provider;
import jakarta.annotation.PostConstruct;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Calls models with a forced tool over a provider's own API shape. External models of commercial
 * providers: a model listed in {@code hestia.ai.logos-routes} goes through the Logos gateway, which
 * relays it to the provider; any other model goes to the provider's own API, if its key is set
 * ({@code hestia.ai.<provider>.*}). Either way the content reaches the provider, so the gateway
 * checks consent before calling here. A Logos model with a tool goes to Logos' Chat Completions API
 * as well, since Spring AI's chat model does not force a tool; it stays on Logos and needs no consent.
 */
@Component
public class DirectProviders {

    @Value("${hestia.ai.openai.api-key:}")
    private String openaiApiKey;

    @Value("${hestia.ai.openai.base-url:}")
    private String openaiBaseUrl;

    @Value("${hestia.ai.anthropic.api-key:}")
    private String anthropicApiKey;

    @Value("${hestia.ai.anthropic.base-url:}")
    private String anthropicBaseUrl;

    @Value("${hestia.ai.gemini.api-key:}")
    private String geminiApiKey;

    @Value("${hestia.ai.gemini.base-url:}")
    private String geminiBaseUrl;

    @Value("${spring.ai.openai.base-url:}")
    private String logosBaseUrl;

    @Value("${spring.ai.openai.api-key:}")
    private String logosApiKey;

    @Value("${spring.ai.openai.chat.completions-path:/v1/chat/completions}")
    private String logosCompletionsPath;

    @Value("${spring.ai.openai.chat.options.model:}")
    private String logosDefaultModel;

    /** The temperature Logos calls without their own get, as on the Spring AI path (LogosChat). */
    @Value("${spring.ai.openai.chat.options.temperature:#{null}}")
    private Double logosDefaultTemperature;

    /** {@code <provider>:<model>=<Logos model id>}, comma-separated; see {@link LogosRoutes}. */
    @Value("${hestia.ai.logos-routes:}")
    private String logosRoutes;

    private volatile Map<String, String> routes;

    /**
     * Providers are immutable and hold a pooled HTTP client, so build each (provider, model)
     * combination once and reuse it across requests.
     */
    private final ConcurrentHashMap<String, DirectProvider> cache = new ConcurrentHashMap<>();

    /** Whether models of {@code provider} can be called: through Logos, or directly with its key. */
    public boolean isConfigured(Provider provider) {
        if (provider != Provider.LOGOS && LogosRoutes.hasProvider(routes(), provider)) {
            return true;
        }
        return switch (provider) {
            case OPENAI -> present(openaiApiKey);
            case ANTHROPIC -> present(anthropicApiKey);
            case GEMINI -> present(geminiApiKey);
            case LOGOS -> false;
        };
    }

    /** Sends {@code request} to its provider; the request must carry a tool (forced structured output). */
    public LlmResponse call(LlmRequest request) {
        if (request.tool() == null) {
            throw new IllegalArgumentException("Direct providers answer through a tool; the request has none");
        }
        Provider provider = request.model().provider();
        String model = request.model().id();
        if (provider == Provider.LOGOS && model == null) {
            model = require(logosDefaultModel, "Logos default model (spring.ai.openai.chat.options.model) is not set");
        }
        DirectProvider client = build(provider, model);
        DirectProvider.ChatResponse res = client.chat(new DirectProvider.ChatRequest(
                request.system(), request.user(), request.tool(), temperature(request), request.limits()));
        DirectProvider.Usage usage = res.usage();
        return new LlmResponse(null, res.toolArgs(), res.model(), provider,
                usage == null ? null : new LlmResponse.Usage(usage.promptTokens(), usage.completionTokens(), null));
    }

    /**
     * The temperature for a Logos model: the request's, else the configured Logos default. None for
     * an external model, relayed or native: the reasoning models of the catalogue (GPT-5.5, for
     * example) refuse any temperature but their own default, so the provider's default applies.
     */
    Double temperature(LlmRequest request) {
        if (request.model().provider() != Provider.LOGOS) {
            return null;
        }
        return request.temperature() != null ? request.temperature() : logosDefaultTemperature;
    }

    DirectProvider build(Provider provider, String model) {
        return cache.computeIfAbsent(provider + ":" + model, k -> create(provider, model));
    }

    private DirectProvider create(Provider provider, String model) {
        String logosModel = routes().get(LogosRoutes.key(provider, model));
        if (logosModel != null) {
            return new LogosRelayProvider(
                require(logosApiKey, provider.name().toLowerCase(Locale.ROOT) + " via Logos requires LOGOS_API_KEY"),
                require(logosBaseUrl, "Logos base URL (spring.ai.openai.base-url) is not set"),
                logosCompletionsPath, provider.name().toLowerCase(Locale.ROOT), logosModel);
        }
        return switch (provider) {
            case OPENAI -> new OpenAiResponsesProvider(
                require(openaiApiKey, "openai provider requires OPENAI_API_KEY"), openaiBaseUrl, model);
            case ANTHROPIC -> new AnthropicProvider(
                require(anthropicApiKey, "anthropic provider requires ANTHROPIC_API_KEY"), anthropicBaseUrl, model);
            case GEMINI -> new GeminiProvider(
                require(geminiApiKey, "gemini provider requires GEMINI_API_KEY"), geminiBaseUrl, model);
            case LOGOS -> new LogosRelayProvider(
                require(logosApiKey, "Logos requires LOGOS_API_KEY"),
                require(logosBaseUrl, "Logos base URL (spring.ai.openai.base-url) is not set"),
                logosCompletionsPath, "logos", model);
        };
    }

    /** A malformed route fails the start, not the first exam that uses it. */
    @PostConstruct
    void checkRoutes() {
        routes();
    }

    private Map<String, String> routes() {
        Map<String, String> parsed = routes;
        if (parsed == null) {
            parsed = LogosRoutes.parse(logosRoutes);
            routes = parsed;
        }
        return parsed;
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static String require(String value, String message) {
        if (!present(value)) {
            throw new AiExceptions.ProviderException(message, 500);
        }
        return value;
    }
}
