package de.tum.cit.hestia.core.internal.security;

import static org.assertj.core.api.Assertions.assertThat;

import de.tum.cit.hestia.TestDatabase;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The actuator as deployed: on its own management port, health open without details, the
 * Prometheus metrics only with the bearer token, and nothing of either on the application port
 * that the clients' nginx proxies to. Tests switch metrics export off unless asked
 * ({@link AutoConfigureObservability}).
 */
@AutoConfigureObservability(tracing = false)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ManagementPortIT {

    private static final String TOKEN = "test-metrics-token";
    private static final Path BACKUP_STATUS = backupStatus();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
        registry.add("management.server.port", () -> "0");
        registry.add("hestia.metrics.token", () -> TOKEN);
        registry.add("hestia.backup.status-file", BACKUP_STATUS::toString);
    }

    /** As the backup container writes it ({@code date -Iseconds}). */
    private static Path backupStatus() {
        try {
            Path file = Files.createTempFile("last-success", "");
            Files.writeString(file, "2026-12-10T01:00:03+01:00\n");
            file.toFile().deleteOnExit();
            return file;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @MockitoBean
    RelyingPartyRegistrationRepository relyingPartyRegistrationRepository;

    @LocalServerPort int appPort;
    @LocalManagementPort int managementPort;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> get(int port, String path, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void metricsNeedTheTokenOnTheManagementPort() throws Exception {
        assertThat(get(managementPort, "/actuator/prometheus", null).statusCode()).isEqualTo(401);
        assertThat(get(managementPort, "/actuator/prometheus", "Bearer wrong").statusCode()).isEqualTo(401);
        assertThat(get(managementPort, "/actuator/prometheus", TOKEN).statusCode()).isEqualTo(401);

        // A request with an id in its path, which must not show up as a label
        String courseId = UUID.randomUUID().toString();
        get(appPort, "/learninggoalhub/api/courses/" + courseId + "/documents", null);

        HttpResponse<String> metrics = get(managementPort, "/actuator/prometheus", "Bearer " + TOKEN);
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body())
                .contains("http_server_requests_seconds_count{")
                .contains("http_server_requests_seconds_bucket{")
                .contains("jvm_memory_used_bytes{")
                .doesNotContain(courseId);
        assertThat(metrics.body().lines()
                .filter(line -> line.startsWith("hestia_backup_last_success_timestamp_seconds "))
                .map(line -> Double.parseDouble(line.substring(line.indexOf(' ') + 1).trim())))
                .containsExactly(1_796_860_803d);
    }

    @Test
    void healthIsOpenWithoutDetailsOnTheManagementPort() throws Exception {
        HttpResponse<String> health = get(managementPort, "/actuator/health", null);
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"UP\"").doesNotContain("components").doesNotContain("details");
        assertThat(get(managementPort, "/actuator/health/liveness", null).statusCode()).isEqualTo(200);
        assertThat(get(managementPort, "/actuator/health/readiness", null).statusCode()).isEqualTo(200);
    }

    @Test
    void nothingElseOfTheActuatorIsOpen() throws Exception {
        assertThat(get(managementPort, "/actuator", "Bearer " + TOKEN).statusCode()).isEqualTo(401);
        assertThat(get(managementPort, "/actuator/env", "Bearer " + TOKEN).statusCode()).isEqualTo(401);
    }

    @Test
    void theApplicationPortServesNoActuator() throws Exception {
        assertThat(get(appPort, "/actuator/prometheus", null).statusCode()).isEqualTo(401);
        assertThat(get(appPort, "/actuator/prometheus", "Bearer " + TOKEN).statusCode()).isEqualTo(401);
        assertThat(get(appPort, "/actuator/health", null).statusCode()).isEqualTo(404);
    }
}
