package de.tum.cit.hestia.ai.internal.direct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.LlmContent;
import de.tum.cit.hestia.ai.LlmRequest;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The transport sends what the request asks for: its temperature, and its own attempts. */
class ProviderHttpCallerTest {

    private static final LlmContent.Tool TOOL = new LlmContent.Tool("answer", "Answer.", Map.of("type", "object"));

    private HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();
    private final CopyOnWriteArrayList<String> bodies = new CopyOnWriteArrayList<>();
    private volatile int status = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            hits.incrementAndGet();
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = (status == 200 ? """
                {"model":"m","choices":[{"message":{"tool_calls":[{"function":{"name":"answer",
                 "arguments":"{\\"a\\":1}"}}]}}]}""" : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private LogosRelayProvider provider() {
        return new LogosRelayProvider("key", "http://localhost:" + server.getAddress().getPort(),
            "/v1/chat/completions", "logos", "Qwen/Qwen4-35B-A3B");
    }

    @Test
    void theOutgoingBodyCarriesTheTemperature() {
        provider().chat(new DirectProvider.ChatRequest(null, new LlmContent.TextContent("q"), TOOL, 0.0, null));

        assertThat(bodies).singleElement().satisfies(body -> assertThat(body).contains("\"temperature\":0.0"));
    }

    @Test
    void theRequestsLimitsSetTheAttempts() {
        status = 503;
        LlmRequest.Limits once = new LlmRequest.Limits(Duration.ofSeconds(5), Duration.ofSeconds(5), 1);

        assertThatThrownBy(() -> provider().chat(
                new DirectProvider.ChatRequest(null, new LlmContent.TextContent("q"), TOOL, null, once)))
            .isInstanceOf(AiExceptions.ProviderException.class);
        assertThat(hits.get()).isEqualTo(1);

        hits.set(0);
        assertThatThrownBy(() -> provider().chat(
                new DirectProvider.ChatRequest(null, new LlmContent.TextContent("q"), TOOL)))
            .isInstanceOf(AiExceptions.ProviderException.class);
        assertThat(hits.get()).isEqualTo(3);
    }
}
