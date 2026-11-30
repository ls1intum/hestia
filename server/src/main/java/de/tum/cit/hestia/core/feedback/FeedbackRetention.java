package de.tum.cit.hestia.core.feedback;

import de.tum.cit.hestia.core.OrgContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Deletes feedback reports two years after they were sent; see server/docs/privacy.md. */
@Service
class FeedbackRetention {

    private static final Logger log = LoggerFactory.getLogger(FeedbackRetention.class);

    /** The privacy policy promises this; not a setting, so it cannot be raised. */
    static final Period RETENTION = Period.ofYears(2);

    /** Advisory lock key of the run (any constant unique within the database). */
    static final long LOCK_KEY = 0x48455354_49413033L;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final DataSource dataSource;
    private final Clock clock = Clock.systemUTC();

    FeedbackRetention(JdbcTemplate jdbc, TransactionTemplate tx, DataSource dataSource) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.dataSource = dataSource;
    }

    /** What a run deleted. {@code skipped}: another instance was running. */
    record Report(boolean skipped, int reports, int failed) {}

    @Scheduled(cron = "0 50 3 * * *")
    void daily() {
        try {
            run(clock.instant());
        } catch (RuntimeException e) {
            log.error("Feedback retention failed", e);
        }
    }

    Report run(Instant now) {
        // One day early: the run is daily, so nothing may still be there at the next run that has
        // passed the two years by then.
        Instant cutoff = now.atOffset(ZoneOffset.UTC).minus(RETENTION).plusDays(1).toInstant();
        try (Connection lockConnection = dataSource.getConnection()) {
            if (!advisoryLock(lockConnection, "pg_try_advisory_lock")) {
                log.info("Feedback retention skipped: another instance is running");
                return new Report(true, 0, 0);
            }
            try {
                return deleteAll(cutoff);
            } finally {
                advisoryLock(lockConnection, "pg_advisory_unlock");
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Feedback retention could not take its lock", e);
        }
    }

    private Report deleteAll(Instant cutoff) {
        // core.organisation has no tenant data and no row-level security.
        List<UUID> orgIds = jdbc.queryForList("select id from core.organisation", UUID.class);
        Timestamp before = Timestamp.from(cutoff);
        int reports = 0;
        int failed = 0;
        for (UUID orgId : orgIds) {
            try {
                int[] deleted = new int[1];
                OrgContext.run(orgId, () -> tx.executeWithoutResult(status -> deleted[0] =
                        jdbc.update("delete from core.feedback where created_at < ?", before)));
                reports += deleted[0];
            } catch (RuntimeException e) {
                failed++;
                log.error("Feedback retention failed for organisation {}", orgId, e);
            }
        }
        log.info("Feedback retention: {} reports deleted (sent before {}), {} organisations failed",
                reports, cutoff, failed);
        return new Report(false, reports, failed);
    }

    private static boolean advisoryLock(Connection connection, String function) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("select " + function + "(?)")) {
            statement.setLong(1, LOCK_KEY);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }
}
