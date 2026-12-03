package de.tum.cit.hestia.core.feedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.tum.cit.hestia.TestDatabase;
import de.tum.cit.hestia.core.OrgContext;
import de.tum.cit.hestia.core.TestLogin;
import de.tum.cit.hestia.core.internal.identity.HestiaPrincipal;
import de.tum.cit.hestia.core.internal.identity.IdentityService;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Feedback button: every logged-in person sends reports with their context, only platform admins of
 * the organisation read and close them, a person sends at most a few per day, and reports are
 * deleted after two years.
 */
@SpringBootTest(properties = {"hestia.feedback.max-per-day=3", "hestia.security.platform-admins=fb-admin"})
@AutoConfigureMockMvc
class FeedbackIT {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    @MockitoBean
    RelyingPartyRegistrationRepository relyingPartyRegistrationRepository;

    @Autowired MockMvc mvc;
    @Autowired IdentityService identities;
    @Autowired FeedbackRetention retention;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    private static final String FEEDBACK = "/core/api/feedback";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final String uni = "feedback-" + run + ".test";

    private RequestPostProcessor as(String user) {
        return TestLogin.as(identities, uni, user);
    }

    private String send(String user, String body) throws Exception {
        return mvc.perform(post(FEEDBACK).with(as(user)).contentType(APPLICATION_JSON)
                        .header("User-Agent", "TestBrowser/1.0").content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void aUserSendsAReportWithItsContext() throws Exception {
        UUID course = UUID.randomUUID();
        String id = JsonPath.read(send("alice-" + run, """
                {"kind":"BUG","text":"  Export bricht ab  ","tool":"LEARNINGGOALHUB",
                 "page":"/learninggoalhub/courses/x?token=secret#top","courseId":"%s",
                 "contactEmail":"alice@uni.test"}""".formatted(course)), "$.id");

        mvc.perform(get(FEEDBACK).with(as("fb-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')].kind", id).value("BUG"))
                .andExpect(jsonPath("$[?(@.id == '%s')].text", id).value("Export bricht ab"))
                .andExpect(jsonPath("$[?(@.id == '%s')].tool", id).value("LEARNINGGOALHUB"))
                .andExpect(jsonPath("$[?(@.id == '%s')].page", id).value("/learninggoalhub/courses/x"))
                .andExpect(jsonPath("$[?(@.id == '%s')].courseId", id).value(course.toString()))
                .andExpect(jsonPath("$[?(@.id == '%s')].userAgent", id).value("TestBrowser/1.0"))
                .andExpect(jsonPath("$[?(@.id == '%s')].contactEmail", id).value("alice@uni.test"))
                .andExpect(jsonPath("$[?(@.id == '%s')].status", id).value("NEW"));
        HestiaPrincipal alice = TestLogin.login(identities, uni, "alice-" + run);
        assertThat(OrgContext.call(alice.orgId(), () -> jdbc.queryForObject(
                "select user_id from core.feedback where id = ?::uuid", UUID.class, id))).isEqualTo(alice.userId());
    }

    @Test
    void refusesAnEmptyTextOrAnInvalidEmail() throws Exception {
        mvc.perform(post(FEEDBACK).with(as("bob-" + run)).contentType(APPLICATION_JSON)
                        .content("{\"kind\":\"WISH\",\"text\":\"  \",\"tool\":\"EXAMLENSE\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(FEEDBACK).with(as("bob-" + run)).contentType(APPLICATION_JSON)
                        .content("{\"kind\":\"WISH\",\"text\":\"x\",\"tool\":\"EXAMLENSE\",\"contactEmail\":\"nope\"}"))
                .andExpect(status().isBadRequest());
        // An address that would add recipients or headers to the admin's mailto: link.
        for (String hostile : new String[] {"x@a.de?cc=evil%40x.com", "x@a.de&bcc=evil@x.com", "x=y@a.de"}) {
            mvc.perform(post(FEEDBACK).with(as("bob-" + run)).contentType(APPLICATION_JSON)
                            .content("{\"kind\":\"WISH\",\"text\":\"x\",\"tool\":\"EXAMLENSE\",\"contactEmail\":\""
                                    + hostile + "\"}"))
                    .andExpect(status().isBadRequest());
        }
        // The course is context only: a value that is no course id does not cost the report.
        send("bob-" + run, "{\"kind\":\"WISH\",\"text\":\"x\",\"tool\":\"WORKSHOPPER\",\"courseId\":\"personal\"}");
    }

    @Test
    void requiresALogin() throws Exception {
        mvc.perform(post(FEEDBACK).with(csrf()).contentType(APPLICATION_JSON)
                        .content("{\"kind\":\"WISH\",\"text\":\"x\",\"tool\":\"EXAMLENSE\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(FEEDBACK)).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdminsReadAndChangeReports() throws Exception {
        String id = JsonPath.read(send("carol-" + run, "{\"kind\":\"WISH\",\"text\":\"Dunkles PDF\",\"tool\":\"WORKSHOPPER\"}"),
                "$.id");

        mvc.perform(get(FEEDBACK).with(as("carol-" + run))).andExpect(status().isForbidden());
        mvc.perform(patch(FEEDBACK + "/" + id).with(as("carol-" + run)).contentType(APPLICATION_JSON)
                        .content("{\"status\":\"DONE\"}"))
                .andExpect(status().isForbidden());
        // An admin of another organisation does not see it.
        mvc.perform(get(FEEDBACK).with(TestLogin.as(identities, "other-" + uni, "fb-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')]", id).isEmpty());
        mvc.perform(patch(FEEDBACK + "/" + id).with(TestLogin.as(identities, "other-" + uni, "fb-admin"))
                        .contentType(APPLICATION_JSON).content("{\"status\":\"DONE\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(get(FEEDBACK).param("status", "NEW").with(as("fb-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '%s')].status", id).value("NEW"));
    }

    @Test
    void closingRemovesTheContactEmail() throws Exception {
        String id = JsonPath.read(send("dave-" + run,
                "{\"kind\":\"BUG\",\"text\":\"x\",\"tool\":\"EXAMLENSE\",\"contactEmail\":\"dave@uni.test\"}"), "$.id");

        mvc.perform(patch(FEEDBACK + "/" + id).with(as("fb-admin")).contentType(APPLICATION_JSON)
                        .content("{\"status\":\"DONE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.contactEmail").doesNotExist());
        UUID orgId = TestLogin.login(identities, uni, "fb-admin").orgId();
        assertThat(OrgContext.call(orgId, () -> jdbc.queryForObject(
                "select contact_email from core.feedback where id = ?::uuid", String.class, id))).isNull();
        mvc.perform(get(FEEDBACK).param("status", "NEW").with(as("fb-admin")))
                .andExpect(jsonPath("$[?(@.id == '%s')]", id).isEmpty());
    }

    @Test
    void aPersonSendsAtMostTheDailyLimit() throws Exception {
        String user = "erin-" + run;
        for (int i = 0; i < 3; i++) {
            send(user, "{\"kind\":\"WISH\",\"text\":\"Wunsch " + i + "\",\"tool\":\"EXAMLENSE\"}");
        }
        mvc.perform(post(FEEDBACK).with(as(user)).contentType(APPLICATION_JSON)
                        .content("{\"kind\":\"WISH\",\"text\":\"einer zu viel\",\"tool\":\"EXAMLENSE\"}"))
                .andExpect(status().isTooManyRequests());
        // The limit is per person.
        send("frank-" + run, "{\"kind\":\"WISH\",\"text\":\"anderer Mensch\",\"tool\":\"EXAMLENSE\"}");
    }

    @Test
    void deletingTheAccountKeepsTheReportWithoutTheLink() throws Exception {
        String id = JsonPath.read(send("gina-" + run, "{\"kind\":\"WISH\",\"text\":\"x\",\"tool\":\"EXAMLENSE\"}"),
                "$.id");
        HestiaPrincipal gina = TestLogin.login(identities, uni, "gina-" + run);
        OrgContext.run(gina.orgId(), () -> jdbc.update("delete from core.app_user where id = ?", gina.userId()));

        assertThat(OrgContext.call(gina.orgId(), () -> jdbc.queryForObject(
                "select count(*) from core.feedback where id = ?::uuid and user_id is null", Integer.class, id)))
                .isEqualTo(1);
    }

    @Test
    void deletesReportsBeforeTheyPassTwoYearsByTheNextRun() throws Exception {
        HestiaPrincipal admin = TestLogin.login(identities, uni, "fb-admin");
        Instant now = Instant.parse("2030-06-15T03:50:00Z");
        OffsetDateTime twoYearsAtNextRun = now.atOffset(ZoneOffset.UTC).minusYears(2).plusDays(1);
        UUID expired = insert(admin.orgId(), twoYearsAtNextRun.minusMinutes(1).toInstant());
        UUID kept = insert(admin.orgId(), twoYearsAtNextRun.plusMinutes(1).toInstant());

        FeedbackRetention.Report report = retention.run(now);

        assertThat(report.skipped()).isFalse();
        assertThat(report.reports()).isGreaterThanOrEqualTo(1);
        assertThat(count(admin.orgId(), expired)).isZero();
        assertThat(count(admin.orgId(), kept)).isEqualTo(1);
    }

    @Test
    void aSecondRetentionInstanceSkips() throws Exception {
        try (Connection other = dataSource.getConnection();
             PreparedStatement lock = other.prepareStatement("select pg_advisory_lock(?)")) {
            lock.setLong(1, FeedbackRetention.LOCK_KEY);
            lock.execute();
            try {
                assertThat(retention.run(Instant.now()).skipped()).isTrue();
            } finally {
                try (PreparedStatement unlock = other.prepareStatement("select pg_advisory_unlock(?)")) {
                    unlock.setLong(1, FeedbackRetention.LOCK_KEY);
                    unlock.execute();
                }
            }
        }
    }

    private UUID insert(UUID orgId, Instant createdAt) throws Exception {
        return OrgContext.call(orgId, () -> jdbc.queryForObject("""
                insert into core.feedback (org_id, kind, text, tool, created_at)
                values (?, 'WISH', 'alt', 'EXAMLENSE', ?) returning id""",
                UUID.class, orgId, Timestamp.from(createdAt)));
    }

    private int count(UUID orgId, UUID id) throws Exception {
        return OrgContext.call(orgId, () -> jdbc.queryForObject("select count(*) from core.feedback where id = ?",
                Integer.class, id));
    }
}
