package de.tum.cit.hestia.core.internal.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;

/**
 * A deployment speaks plain HTTP to the server behind its proxies, so the cookies must be marked
 * Secure explicitly there; local development on http://localhost must keep working without.
 */
class SecureCookiesTest {

    @Test
    void sessionCookieIsSecureOnADeployment() throws Exception {
        MockServletContext context = new MockServletContext();
        config("Staging").secureSessionCookieOnDeployments().onStartup(context);
        assertThat(context.getSessionCookieConfig().isSecure()).isTrue();
    }

    @Test
    void sessionCookieIsLeftAloneInLocalDevelopment() throws Exception {
        MockServletContext context = new MockServletContext();
        config(null).secureSessionCookieOnDeployments().onStartup(context);
        assertThat(context.getSessionCookieConfig().isSecure()).isFalse();
    }

    @Test
    void csrfCookieIsSecureOnADeploymentEvenOverPlainHttp() {
        assertThat(csrfCookie(true)).contains("Secure");
    }

    @Test
    void csrfCookieOverPlainHttpInLocalDevelopmentIsNotSecure() {
        assertThat(csrfCookie(false)).doesNotContain("Secure").contains("XSRF-TOKEN=");
    }

    private static String csrfCookie(boolean secure) {
        CookieCsrfTokenRepository repository = SpaCsrf.repository(secure);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSecure(false);
        MockHttpServletResponse response = new MockHttpServletResponse();
        CsrfToken token = repository.generateToken(request);
        repository.saveToken(token, request, response);
        return response.getHeader("Set-Cookie");
    }

    private static CoreSecurityConfig config(String deployTarget) {
        MockEnvironment env = new MockEnvironment();
        if (deployTarget != null) {
            env.setProperty("HESTIA_DEPLOY_TARGET", deployTarget);
        }
        return new CoreSecurityConfig(env);
    }
}
