package de.tum.cit.hestia.core.internal.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import de.tum.cit.hestia.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The start of a SAML login is limited per client address (behind the proxy: {@code X-Client-Ip}),
 * so one client cannot crowd out the stored authentication requests of everyone else.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LoginStartRateLimitIT {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
        registry.add("hestia.rate-limit.login-starts", () -> "3");
        registry.add("hestia.rate-limit.login-window", () -> "10m");
        registry.add("app.ratelimit.behind-proxy", () -> "true");
    }

    @MockitoBean
    RelyingPartyRegistrationRepository relyingPartyRegistrationRepository;

    @Autowired MockMvc mvc;

    private int start(String clientIp) throws Exception {
        return mvc.perform(get("/saml2/authenticate/tum").header("X-Client-Ip", clientIp))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void aClientIsRefusedAboveTheLimitWhileOthersCanStillLogIn() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(start("203.0.113.7")).isNotEqualTo(429);
        }
        assertThat(start("203.0.113.7")).isEqualTo(429);
        assertThat(start("203.0.113.8")).isNotEqualTo(429);

        // Other paths of the same client are not counted against the login start.
        assertThat(mvc.perform(get("/actuator/health").header("X-Client-Ip", "203.0.113.7"))
                .andReturn().getResponse().getStatus()).isNotEqualTo(429);
    }
}
