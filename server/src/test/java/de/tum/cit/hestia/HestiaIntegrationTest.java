package de.tum.cit.hestia;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Base of the tests that need the whole server with its default configuration, the test database and
 * MockMvc. Extend it instead of repeating the setup: Spring starts the server once for all test
 * classes with the same setup, but a {@code @DynamicPropertySource} method of its own makes a class's
 * setup different, which costs another server start of several seconds.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class HestiaIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    /** The identity provider's metadata is fetched over the network; not needed to start. */
    @MockitoBean
    RelyingPartyRegistrationRepository relyingPartyRegistrationRepository;
}
