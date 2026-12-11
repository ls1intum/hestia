package de.tum.cit.hestia.ai.internal;

import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientAsync;
import com.openai.core.Timeout;
import com.openai.errors.OpenAIException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.completions.CompletionUsage;
import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.LlmContent;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.Provider;
import io.micrometer.observation.ObservationRegistry;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.setup.OpenAiSetup;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

/**
 * Calls the Logos gateway (OpenAI-compatible) through Spring AI's OpenAI chat model.
 *
 * <p>The gateway's address, key and default options come from {@code spring.ai.openai.*}. Timeouts and
 * retries are Hestia's own: Spring AI 2 talks to the gateway through the OpenAI Java SDK, whose built-in
 * retry caps its back-off at eight seconds and cannot ride out the gateway's rate limiting. So every
 * model here runs with the SDK's retries off, and this class retries transient failures itself.
 *
 * <p>The application-wide model has the long timeouts and the patient retry ladder of the extraction
 * runs ({@code hestia.llm.*}); a request with its own {@link LlmRequest.Limits} gets a model with those
 * instead (same gateway, options and credentials), built once per set of limits.
 *
 * <p>Errors reach callers as {@link AiExceptions}, the same types the direct providers throw.
 */
@Component
class LogosChat {

    private final OpenAiChatOptions defaults;
    private final ObservationRegistry observations;
    private final String baseUrl;
    private final String apiKey;
    private final Target standard;
    private final Map<LlmRequest.Limits, Target> limited = new ConcurrentHashMap<>();

    /** A model with its timeouts, and the retry ladder that goes with them. */
    private record Target(OpenAiChatModel model, RetryTemplate retry) {
    }

    LogosChat(OpenAiChatModel configured, Environment env, ObjectProvider<ObservationRegistry> observations) {
        this.defaults = configured.getOptions();
        this.observations = observations.getIfUnique(() -> ObservationRegistry.NOOP);
        this.baseUrl = apiBaseUrl(env.getRequiredProperty("spring.ai.openai.base-url"));
        this.apiKey = env.getProperty("spring.ai.openai.api-key", "");
        this.standard = target(
                duration(env, "hestia.llm.connect-timeout", "20s"),
                duration(env, "hestia.llm.read-timeout", "10m"),
                retry(env.getProperty("hestia.llm.retry.max-attempts", Integer.class, 8),
                        duration(env, "hestia.llm.retry.backoff.initial-interval", "1s"),
                        env.getProperty("hestia.llm.retry.backoff.multiplier", Double.class, 2.0),
                        duration(env, "hestia.llm.retry.backoff.max-interval", "60s")));
    }

    LlmResponse call(LlmRequest request) {
        if (request.tool() != null) {
            throw new IllegalArgumentException("Tool calls are not supported on Logos");
        }
        List<Message> messages = new ArrayList<>(2);
        if (request.system() != null) {
            messages.add(new SystemMessage(request.system()));
        }
        messages.add(userMessage(request.user()));

        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder();
        if (request.model().id() != null) {
            options.model(request.model().id());
        }
        if (request.temperature() != null) {
            options.temperature(request.temperature());
        }
        Prompt prompt = new Prompt(messages, options.build());
        Target target = request.limits() == null ? standard : limited.computeIfAbsent(request.limits(), this::target);
        ChatResponse response = invoke(target.retry(), () -> target.model().call(prompt));

        String text = response.getResult() == null ? null : response.getResult().getOutput().getText();
        String actualModel = response.getMetadata() == null ? request.model().id() : response.getMetadata().getModel();
        return new LlmResponse(text, null, actualModel, Provider.LOGOS, usage(response));
    }

    private static UserMessage userMessage(LlmContent.UserContent content) {
        if (content instanceof LlmContent.TextContent text) {
            return new UserMessage(text.text());
        }
        LlmContent.MultipartContent multipart = (LlmContent.MultipartContent) content;
        StringBuilder text = new StringBuilder();
        List<Media> media = new ArrayList<>();
        for (LlmContent.ContentPart part : multipart.parts()) {
            switch (part) {
                case LlmContent.TextPart t -> {
                    if (!text.isEmpty()) {
                        text.append("\n\n");
                    }
                    text.append(t.text());
                }
                case LlmContent.ImageUrlPart image -> media.add(media(image.url()));
                case LlmContent.FilePart file ->
                        throw new IllegalArgumentException("File parts are not supported on Logos: " + file.filename());
            }
        }
        return UserMessage.builder().text(text.toString()).media(media).build();
    }

    /** A data URL becomes inline bytes; any other URL is passed on as is. */
    static Media media(String url) {
        if (url.startsWith("data:")) {
            int comma = url.indexOf(',');
            String meta = url.substring("data:".length(), comma);
            int semi = meta.indexOf(';');
            MimeType mime = MimeTypeUtils.parseMimeType(semi >= 0 ? meta.substring(0, semi) : meta);
            byte[] bytes = Base64.getDecoder().decode(url.substring(comma + 1));
            return new Media(mime, new ByteArrayResource(bytes));
        }
        return new Media(MimeTypeUtils.IMAGE_PNG, URI.create(url));
    }

    private static LlmResponse.Usage usage(ChatResponse response) {
        if (response.getMetadata() == null || response.getMetadata().getUsage() == null) {
            return LlmResponse.Usage.NONE;
        }
        Usage usage = response.getMetadata().getUsage();
        Integer reasoning = usage.getNativeUsage() instanceof CompletionUsage openAi
                ? openAi.completionTokensDetails()
                        .flatMap(details -> details.reasoningTokens())
                        .map(Long::intValue)
                        .orElse(null)
                : null;
        return new LlmResponse.Usage(usage.getPromptTokens(), usage.getCompletionTokens(), reasoning);
    }

    /**
     * The SDK's errors as {@link AiExceptions}: 429 is a rate limit, 402 exhausted credit, any other
     * status a provider error with that status, and a transport failure or timeout status 0. The
     * message names only the status; the SDK's message, which quotes the gateway's response, stays in
     * the cause for the log.
     */
    static RuntimeException translate(RuntimeException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof OpenAIServiceException service) {
                int status = service.statusCode();
                String message = "Logos answered HTTP " + status;
                RuntimeException translated = switch (status) {
                    case 429 -> new AiExceptions.RateLimitException(message);
                    case 402 -> new AiExceptions.PaymentRequiredException(message);
                    default -> new AiExceptions.ProviderException(message, status);
                };
                translated.initCause(error);
                return translated;
            }
            if (cause instanceof OpenAIIoException) {
                RuntimeException translated = new AiExceptions.ProviderException(
                        "Logos could not be reached or did not answer in time", 0);
                translated.initCause(error);
                return translated;
            }
            if (cause instanceof OpenAIException) {
                break;
            }
        }
        return error;
    }

    private Target target(LlmRequest.Limits limits) {
        return target(limits.connectTimeout(), limits.readTimeout(),
                retry(limits.maxAttempts(), Duration.ofSeconds(2), 2, Duration.ofSeconds(10)));
    }

    private Target target(Duration connectTimeout, Duration readTimeout, RetryTemplate retry) {
        Timeout timeout = Timeout.builder()
                .connect(connectTimeout).read(readTimeout).write(readTimeout).request(readTimeout).build();
        OpenAIClient client = OpenAiSetup.setupSyncClient(baseUrl, apiKey, null, null, null, null, false, false,
                        null, readTimeout, 0, null, null, observations, null, List.of())
                .withOptions(options -> options.timeout(timeout));
        OpenAIClientAsync async = OpenAiSetup.setupAsyncClient(baseUrl, apiKey, null, null, null, null, false, false,
                        null, readTimeout, 0, null, null, observations, null, List.of())
                .withOptions(options -> options.timeout(timeout));
        OpenAiChatModel model = OpenAiChatModel.builder()
                .openAiClient(client)
                .openAiClientAsync(async)
                .options(defaults)
                .observationRegistry(observations)
                .build();
        return new Target(model, retry);
    }

    /**
     * Calls the model, translating its errors, and retries the transient ones (rate limit, 5xx,
     * timeouts) along the ladder. The caller gets the last error once the attempts run out.
     */
    static <T> T invoke(RetryTemplate retry, Supplier<T> call) {
        return retry.invoke(() -> {
            try {
                return call.get();
            } catch (RuntimeException e) {
                throw translate(e);
            }
        });
    }

    /** Randomized exponential back-off, so concurrent workers do not retry in lockstep. */
    static RetryTemplate retry(int maxAttempts, Duration initial, double multiplier, Duration max) {
        return new RetryTemplate(RetryPolicy.builder()
                .maxRetries(maxAttempts - 1)
                .predicate(e -> e instanceof RuntimeException runtime && AiExceptions.isTransient(runtime))
                .delay(initial)
                .multiplier(multiplier)
                .maxDelay(max)
                .jitter(initial)
                .build());
    }

    /**
     * {@code spring.ai.openai.base-url} names the gateway itself (as it did with Spring AI 1); the SDK
     * expects the API root, to which it appends {@code chat/completions}.
     */
    static String apiBaseUrl(String gateway) {
        String trimmed = gateway.endsWith("/") ? gateway.substring(0, gateway.length() - 1) : gateway;
        return trimmed.endsWith("/v1") ? trimmed : trimmed + "/v1";
    }

    private static Duration duration(Environment env, String key, String fallback) {
        return DurationStyle.detectAndParse(env.getProperty(key, fallback));
    }
}
