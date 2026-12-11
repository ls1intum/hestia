package de.tum.cit.hestia.core.internal.security;

import static org.springframework.security.config.Customizer.withDefaults;

import de.tum.cit.hestia.core.internal.identity.IdentityService;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.saml2.provider.service.authentication.AbstractSaml2AuthenticationRequest;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.security.saml2.provider.service.web.Saml2AuthenticationRequestRepository;
import org.springframework.security.saml2.provider.service.web.Saml2WebSsoAuthenticationRequestFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The one security filter chain of the server, session based. One SAML service provider
 * (registration {@code tum}) without module prefix; with a federation (DFN-AAI) every identity
 * provider of it may log in through the same service provider ({@link FederatedRegistrations}),
 * chosen on {@link DiscoveryPage}; the clients' nginx proxies {@code /saml2/**} and
 * {@code /login/saml2/**} with the client's prefix in X-Forwarded-Prefix, so after the login the
 * redirect to "/" leads back to the client that started it.
 *
 * <p>Open: health endpoints, the service provider metadata, the error page and the OpenAPI
 * documents (if enabled). Admin only: ExamLense's admin and parse-metrics endpoints. Everything
 * else needs a login; without one the answer is 401, never a redirect. CSRF protection is on: the
 * clients echo the {@code XSRF-TOKEN} cookie in the {@code X-XSRF-TOKEN} header.
 *
 * <p>Actuator: the chain also guards the management port (Spring Boot registers it there too).
 * Only on a separate management port ({@code management.server.port}, the deployments' 8081) are
 * the Prometheus metrics served, and only with the bearer token {@code hestia.metrics.token}; on the
 * application port every actuator endpoint but health is refused.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class CoreSecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(CoreSecurityConfig.class);

    private static final PathPatternRequestMatcher.Builder PATHS = PathPatternRequestMatcher.withDefaults();

    /** Requests of the materials module that start model calls (upload included: the bookmark judge reads the outline). */
    static final RequestMatcher LLM_REQUESTS = new OrRequestMatcher(
            PATHS.matcher(HttpMethod.POST, "/learninggoalhub/api/courses/*/extract"),
            PATHS.matcher(HttpMethod.POST, "/learninggoalhub/api/courses/*/competency-tree"),
            PATHS.matcher(HttpMethod.POST, "/learninggoalhub/api/courses/*/documents"),
            PATHS.matcher(HttpMethod.POST, "/learninggoalhub/api/courses/*/exam-tasks/learning-goals"),
            PATHS.matcher(HttpMethod.POST, "/learninggoalhub/api/courses/*/learning-goals/topic-search/**"),
            PATHS.matcher(HttpMethod.POST, "/learninggoalhub/api/courses/*/learning-goals/terminal/generated"));

    /**
     * The start of a SAML login: each one stores an authentication request until the identity
     * provider answers ({@link #samlAuthenticationRequests}), so it has its own per-address limit.
     */
    static final RequestMatcher LOGIN_START = PATHS.matcher("/saml2/authenticate/**");

    /** The assessment module (ExamLense) has its own per-address request limit. */
    static final RequestMatcher ASSESSMENT = PATHS.matcher("/examlense/**");

    private final Environment env;

    CoreSecurityConfig(Environment env) {
        this.env = env;
    }

    /**
     * The development login must never meet production, nor impersonate anyone on a deployment; and a
     * deployment must not run a JVM open to Java4Shell.
     */
    @PostConstruct
    void validateProfiles() {
        DeployGuard.check(Arrays.asList(env.getActiveProfiles()), env.getProperty("HESTIA_DEPLOY_TARGET"),
                devLoginImpersonation());
        Java4ShellGuard.check(env.getProperty("HESTIA_DEPLOY_TARGET"));
    }

    private boolean devLoginImpersonation() {
        return env.getProperty("hestia.dev-login.impersonation", Boolean.class, false);
    }

    /** A deployment (Staging or Production) names its target; local development does not. */
    private boolean deployed() {
        String target = env.getProperty("HESTIA_DEPLOY_TARGET");
        return target != null && !target.isBlank();
    }

    /**
     * Marks the session cookie {@code Secure} on a deployment. The deployments are reached only over
     * HTTPS, but Tomcat is spoken to over plain HTTP behind the proxies and would leave the flag off.
     * Local development on http://localhost keeps the cookie without it.
     */
    @Bean
    ServletContextInitializer secureSessionCookieOnDeployments() {
        boolean deployed = deployed();
        return servletContext -> {
            if (deployed) {
                servletContext.getSessionCookieConfig().setSecure(true);
            }
        };
    }

    @Bean
    SecurityFilterChain hestiaFilterChain(
            HttpSecurity http,
            IdentityService identities,
            RelyingPartyRegistrationRepository configuredRegistrations,
            FederationMetadata federation,
            Saml2AuthenticationRequestRepository<AbstractSaml2AuthenticationRequest> authenticationRequests,
            @Value("${hestia.federation.home-label:TUM}") String homeLabel,
            @Value("${hestia.rate-limit.llm-requests:0}") int llmRequestLimit,
            @Value("${hestia.rate-limit.window:10m}") Duration llmRequestWindow,
            @Value("${app.ratelimit.requests:300}") int assessmentRequestLimit,
            @Value("${app.ratelimit.window-seconds:10}") long assessmentWindowSeconds,
            @Value("${app.ratelimit.behind-proxy:false}") boolean behindProxy,
            @Value("${app.ratelimit.trusted-proxy-hops:2}") int trustedProxyHops,
            @Value("${hestia.rate-limit.login-starts:30}") int loginStartLimit,
            @Value("${hestia.rate-limit.login-window:1m}") Duration loginStartWindow,
            @Value("${app.cors.allowed-origins:}") String assessmentCorsOrigins,
            @Value("${hestia.metrics.token:}") String metricsToken,
            ManagementPort managementPort) throws Exception {

        LlmRateLimitFilter llmRateLimit = new LlmRateLimitFilter(
                LLM_REQUESTS, llmRequestLimit, llmRequestWindow, Clock.systemUTC());
        OncePerRequestFilter assessmentRateLimit = only(ASSESSMENT, new RateLimitFilter(
                assessmentRequestLimit, assessmentWindowSeconds, behindProxy, trustedProxyHops));

        FederatedRegistrations registrations = new FederatedRegistrations(configuredRegistrations, federation);

        if (loginStartLimit > 0) { // a limit of 0 is off
            // Before Spring's filter that answers the login start, so a refused start stores nothing.
            http.addFilterBefore(only(LOGIN_START, new RateLimitFilter(loginStartLimit,
                    Math.max(1, loginStartWindow.toSeconds()), behindProxy, trustedProxyHops)),
                    Saml2WebSsoAuthenticationRequestFilter.class);
        }

        http
            .cors(cors -> cors.configurationSource(assessmentCors(assessmentCorsOrigins)))
            .csrf(csrf -> csrf
                .csrfTokenRepository(SpaCsrf.repository(deployed()))
                .csrfTokenRequestHandler(new SpaCsrf.RequestHandler()))
            .addFilterAfter(new SpaCsrf.CookieFilter(), BasicAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> {
                auth
                // Central monitoring scrapes the metrics on the management port, with the token
                .requestMatchers(managementPort.matcher("/actuator/prometheus")).access(bearerToken(metricsToken))
                // Container healthcheck, post-deploy smoke check, the modules' own health endpoints
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                // Metrics and any other actuator endpoint: never on the application port, even with a login
                .requestMatchers("/actuator", "/actuator/**").denyAll()
                .requestMatchers(HttpMethod.GET, "/examlense/api/healthz", "/workshopper/api/workshop/health").permitAll()
                // Central IT fetches the service provider metadata to register us; it must stay open.
                .requestMatchers("/saml2/service-provider-metadata/**").permitAll()
                // Choosing the home university before the login
                .requestMatchers(HttpMethod.GET, DiscoveryPage.PATH).permitAll()
                // Container error dispatch (an aborted SSE stream is re-dispatched here)
                .requestMatchers("/error").permitAll()
                // The OpenAPI contract, where springdoc is enabled; it documents only what the modules register.
                .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // CORS preflight of the ExamLense client in development
                .requestMatchers(HttpMethod.OPTIONS, "/examlense/**").permitAll()
                // Cross-user surfaces of ExamLense: platform admins only
                .requestMatchers("/examlense/api/admin/**", "/examlense/api/parse-metrics").hasRole("ADMIN")
                .anyRequest().authenticated();
            })
            .saml2Login(saml2 -> saml2
                .relyingPartyRegistrationRepository(registrations)
                .authenticationConverter(new FederatedTokenConverter(registrations, authenticationRequests))
                .authenticationManager(new ProviderManager(new SamlLogin(identities, federation)))
                .defaultSuccessUrl("/", true)
                .failureHandler((request, response, e) -> {
                    // The reason helps whoever tests a new identity provider; it names no user.
                    log.warn("SAML login rejected: {}", e.getMessage());
                    response.sendError(HttpStatus.FORBIDDEN.value(), "Login rejected");
                }))
            .saml2Metadata(withDefaults())
            .logout(logout -> logout
                .logoutRequestMatcher(PATHS.matcher(HttpMethod.POST, "/*/api/logout"))
                .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .addFilterBefore(llmRateLimit, AnonymousAuthenticationFilter.class)
            .addFilterBefore(assessmentRateLimit, AnonymousAuthenticationFilter.class)
            .addFilterAfter(new OrgContextFilter(), AnonymousAuthenticationFilter.class)
            .addFilterBefore(new DiscoveryPage(federation, registrations, homeLabel), BasicAuthenticationFilter.class);

        if (env.matchesProfiles("local")) {
            http.addFilterBefore(new DevAuthFilter(identities, devLoginImpersonation()), AnonymousAuthenticationFilter.class);
        }
        return http.build();
    }

    @Bean
    ManagementPort managementPort() {
        return new ManagementPort();
    }

    /**
     * The port of a separate management server ({@code management.server.port}), once it runs. Its
     * requests are told apart by the port they arrived on (the socket's, not the Host header).
     */
    static final class ManagementPort implements ApplicationListener<WebServerInitializedEvent> {

        private volatile int port = -1;

        @Override
        public void onApplicationEvent(WebServerInitializedEvent event) {
            if ("management".equals(event.getApplicationContext().getServerNamespace())) {
                port = event.getWebServer().getPort();
            }
        }

        /** Matches {@code path} only on the management port; never without a separate one. */
        RequestMatcher matcher(String path) {
            RequestMatcher onPath = PATHS.matcher(path);
            return request -> port > 0 && request.getLocalPort() == port && onPath.matches(request);
        }
    }

    /**
     * Grants a request that carries {@code Authorization: Bearer <token>}; with no token configured,
     * none. Compared in constant time.
     */
    static AuthorizationManager<RequestAuthorizationContext> bearerToken(String token) {
        byte[] expected = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        boolean configured = token != null && !token.isBlank();
        return (authentication, context) -> {
            String header = context.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
            return new AuthorizationDecision(configured && header != null
                    && MessageDigest.isEqual(expected, header.getBytes(StandardCharsets.UTF_8)));
        };
    }

    /**
     * The SAML requests in flight, found again by RelayState: the identity provider's cross-site POST
     * comes without the session cookie. As a bean, Spring's login filters use it too.
     */
    @Bean
    Saml2AuthenticationRequestRepository<AbstractSaml2AuthenticationRequest> samlAuthenticationRequests() {
        return new RelayStateAuthenticationRequests(Duration.ofMinutes(15), 10_000, Clock.systemUTC());
    }

    /** ExamLense's development client may call from another origin; no other module allows that. */
    private static UrlBasedCorsConfigurationSource assessmentCors(String allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("Content-Type"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/examlense/**", config);
        return source;
    }

    /** Applies {@code filter} only to requests that {@code matcher} matches. */
    private static OncePerRequestFilter only(RequestMatcher matcher, OncePerRequestFilter filter) {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                if (matcher.matches(request)) {
                    filter.doFilter(request, response, chain);
                } else {
                    chain.doFilter(request, response);
                }
            }
        };
    }
}
