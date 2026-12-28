package de.tum.cit.hestia.materials.intake;

import static org.assertj.core.api.Assertions.assertThat;

import de.tum.cit.hestia.core.OrgContext;
import de.tum.cit.hestia.materials.MaterialsTestBase;
import de.tum.cit.hestia.materials.MaterialsTestConfiguration;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

// The daily limit under parallel uploads (#247) and the deletion after the retention period (#237).
@Import(MaterialsTestConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc // shares the server start with the MockMvc tests
class IntakeLimitAndRetentionTest extends MaterialsTestBase {

    @Autowired
    private IntakeService service;

    @Autowired
    private IntakeRetention retention;

    @Autowired
    private IntakeTerms terms;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Test
    void parallelSubmissionsDoNotExceedTheDailyLimit() throws Exception {
        String submitter = "teacher-" + UUID.randomUUID();
        UUID orgId = OrgContext.require();
        int parallel = 16;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(parallel);
        try {
            List<Future<HttpStatus>> results = new ArrayList<>();
            for (int i = 0; i < parallel; i++) {
                IntakeService.NewSubmission request = submission("a" + i + ".pdf");
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        OrgContext.call(orgId, () -> service.submit(submitter, request));
                        return HttpStatus.CREATED;
                    } catch (ResponseStatusException e) {
                        return HttpStatus.valueOf(e.getStatusCode().value());
                    }
                }));
            }
            start.countDown();
            int created = 0;
            int refused = 0;
            for (Future<HttpStatus> result : results) {
                HttpStatus status = result.get();
                if (status == HttpStatus.CREATED) {
                    created++;
                } else if (status == HttpStatus.TOO_MANY_REQUESTS) {
                    refused++;
                }
            }
            assertThat(created).isEqualTo(10);
            assertThat(refused).isEqualTo(parallel - 10);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from materials.intake_submission where submitter_id = ?",
                Integer.class, submitter)).isEqualTo(10);
    }

    @Test
    void deletesSubmissionsAndTheirFilesBeforeTheyPassThreeYearsByTheNextRun() {
        Instant now = Instant.parse("2030-06-15T03:45:00Z");
        // Three years old by the next daily run: deleted now. One minute younger: left for that run.
        OffsetDateTime threeYearsAtNextRun = now.atOffset(ZoneOffset.UTC).minusYears(3).plusDays(1);
        UUID expired = insertSubmission(threeYearsAtNextRun.minusMinutes(1).toInstant());
        UUID kept = insertSubmission(threeYearsAtNextRun.plusMinutes(1).toInstant());

        IntakeRetention.Report report = retention.run(now);

        assertThat(report.skipped()).isFalse();
        assertThat(report.submissions()).isGreaterThanOrEqualTo(1);
        assertThat(count("materials.intake_submission", "id", expired)).isZero();
        assertThat(count("materials.intake_file", "submission_id", expired)).isZero();
        assertThat(count("materials.intake_submission", "id", kept)).isEqualTo(1);
        assertThat(count("materials.intake_file", "submission_id", kept)).isEqualTo(2);
    }

    @Test
    void aSecondInstanceSkips() throws Exception {
        try (Connection other = dataSource.getConnection();
             PreparedStatement lock = other.prepareStatement("select pg_advisory_lock(?)")) {
            lock.setLong(1, IntakeRetention.LOCK_KEY);
            lock.execute();
            try {
                assertThat(retention.run(Instant.now()).skipped()).isTrue();
            } finally {
                try (PreparedStatement unlock = other.prepareStatement("select pg_advisory_unlock(?)")) {
                    unlock.setLong(1, IntakeRetention.LOCK_KEY);
                    unlock.execute();
                }
            }
        }
    }

    private IntakeService.NewSubmission submission(String fileName) {
        List<MultipartFile> files = List.of(new MockMultipartFile("files", fileName, "application/pdf",
                new byte[] {1, 2, 3}));
        return new IntakeService.NewSubmission(terms.current().version(), terms.current().sha256(), true, true,
                false, null, null, null, files);
    }

    private UUID insertSubmission(Instant createdAt) {
        UUID orgId = OrgContext.require();
        UUID id = jdbc.queryForObject("""
                insert into materials.intake_submission (org_id, submitter_id, terms_version, terms_sha256,
                    confirmed_terms, consent_research, created_at)
                values (?, ?, 'test', 'test', true, true, ?) returning id""",
                UUID.class, orgId, "teacher-" + UUID.randomUUID(), Timestamp.from(createdAt));
        for (String name : new String[] {"a.pdf", "b.pdf"}) {
            jdbc.update("""
                    insert into materials.intake_file (org_id, submission_id, original_name, size_bytes, sha256, bytes,
                        created_at)
                    values (?, ?, ?, 1, 'test', '\\x01'::bytea, ?)""", orgId, id, name, Timestamp.from(createdAt));
        }
        return id;
    }

    private int count(String table, String column, UUID id) {
        return jdbc.queryForObject("select count(*) from " + table + " where " + column + " = ?", Integer.class, id);
    }
}
