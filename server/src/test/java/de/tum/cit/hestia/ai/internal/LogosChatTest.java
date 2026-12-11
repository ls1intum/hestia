package de.tum.cit.hestia.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.openai.core.http.Headers;
import com.openai.errors.InternalServerException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnexpectedStatusCodeException;
import de.tum.cit.hestia.ai.AiExceptions;
import org.junit.jupiter.api.Test;

class LogosChatTest {

    private static final Headers NO_HEADERS = Headers.builder().build();

    @Test
    void mapsTheSdksErrorsToTheGatewayExceptions() {
        RuntimeException rateLimited = LogosChat.translate(
                RateLimitException.builder().headers(NO_HEADERS).build());
        assertThat(rateLimited).isInstanceOf(AiExceptions.RateLimitException.class)
                .hasMessage("Logos answered HTTP 429");
        assertThat(AiExceptions.isTransient(rateLimited)).isTrue();

        RuntimeException unavailable = LogosChat.translate(
                InternalServerException.builder().statusCode(503).headers(NO_HEADERS).build());
        assertThat(unavailable).isInstanceOf(AiExceptions.ProviderException.class);
        assertThat(((AiExceptions.ProviderException) unavailable).status()).isEqualTo(503);
        assertThat(AiExceptions.isTransient(unavailable)).isTrue();

        RuntimeException payment = LogosChat.translate(
                UnexpectedStatusCodeException.builder().statusCode(402).headers(NO_HEADERS).build());
        assertThat(payment).isInstanceOf(AiExceptions.PaymentRequiredException.class);

        RuntimeException timeout = LogosChat.translate(new OpenAIIoException("Request failed", null));
        assertThat(((AiExceptions.ProviderException) timeout).status()).isZero();
        assertThat(AiExceptions.isTransient(timeout)).isTrue();
    }

    @Test
    void keepsTheGatewaysResponseOutOfTheMessage() {
        RuntimeException translated = LogosChat.translate(
                RateLimitException.builder().headers(NO_HEADERS).build());
        assertThat(translated.getMessage()).isEqualTo("Logos answered HTTP 429");
        assertThat(translated.getCause()).isInstanceOf(RateLimitException.class);
    }

    @Test
    void leavesOtherErrorsAlone() {
        IllegalStateException other = new IllegalStateException("no choices");
        assertThat(LogosChat.translate(other)).isSameAs(other);
    }

    @Test
    void pointsTheSdkAtTheGatewaysApiRoot() {
        assertThat(LogosChat.apiBaseUrl("https://logos.aet.cit.tum.de")).isEqualTo("https://logos.aet.cit.tum.de/v1");
        assertThat(LogosChat.apiBaseUrl("http://localhost:4010/")).isEqualTo("http://localhost:4010/v1");
        assertThat(LogosChat.apiBaseUrl("http://localhost:4010/v1")).isEqualTo("http://localhost:4010/v1");
    }
}
