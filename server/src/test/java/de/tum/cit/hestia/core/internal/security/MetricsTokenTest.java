package de.tum.cit.hestia.core.internal.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/** The bearer token in front of /actuator/prometheus on the management port. */
class MetricsTokenTest {

    private static boolean granted(String token, String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/prometheus");
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return CoreSecurityConfig.bearerToken(token).authorize(() -> null, new RequestAuthorizationContext(request))
                .isGranted();
    }

    @Test
    void onlyTheConfiguredBearerTokenIsGranted() {
        assertThat(granted("s3cret", "Bearer s3cret")).isTrue();
        assertThat(granted("s3cret", null)).isFalse();
        assertThat(granted("s3cret", "Bearer other")).isFalse();
        assertThat(granted("s3cret", "s3cret")).isFalse();
        assertThat(granted("s3cret", "Basic czNjcmV0")).isFalse();
    }

    @Test
    void withoutAConfiguredTokenNothingIsGranted() {
        assertThat(granted("", null)).isFalse();
        assertThat(granted("", "Bearer ")).isFalse();
        assertThat(granted(null, "Bearer null")).isFalse();
    }
}
