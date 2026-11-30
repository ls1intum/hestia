package de.tum.cit.hestia.materials.intake;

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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes intake submissions with their files once they are older than the retention period the
 * terms promise ({@code hestia.intake.retention}, default three years from the upload). Runs once a
 * day ({@code hestia.intake.retention-cron}, default 03:45 server time), one organisation at a time
 * with its {@link OrgContext} (row-level security), each in a transaction of its own. Only one
 * instance runs at a time (Postgres advisory lock). The files are rows of
 * {@code materials.intake_file}; nothing of a submission is stored outside the database.
 */
@Service
class IntakeRetention {

    private static final Logger log = LoggerFactory.getLogger(IntakeRetention.class);

    /** Advisory lock key of the run (any constant unique within the database). */
    static final long LOCK_KEY = 0x48455354_49413032L;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final DataSource dataSource;
    private final Period retention;
    private final Clock clock = Clock.systemUTC();

    IntakeRetention(JdbcTemplate jdbc, TransactionTemplate tx, DataSource dataSource,
                    @Value("${hestia.intake.retention:P3Y}") Period retention) {
        if (retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("hestia.intake.retention must be positive: " + retention);
        }
        this.jdbc = jdbc;
        this.tx = tx;
        this.dataSource = dataSource;
        this.retention = retention;
    }

    /** What a run deleted. {@code skipped}: another instance was running. */
    record Report(boolean skipped, int submissions, int files, int failed) {}

    @Scheduled(cron = "${hestia.intake.retention-cron:0 45 3 * * *}")
    void daily() {
        try {
            run(clock.instant());
        } catch (RuntimeException e) {
            log.error("Intake retention failed", e);
        }
    }

    Report run(Instant now) {
        Instant cutoff = now.atOffset(ZoneOffset.UTC).minus(retention).toInstant();
        try (Connection lockConnection = dataSource.getConnection()) {
            if (!advisoryLock(lockConnection, "pg_try_advisory_lock")) {
                log.info("Intake retention skipped: another instance is running");
                return new Report(true, 0, 0, 0);
            }
            try {
                return deleteAll(cutoff);
            } finally {
                advisoryLock(lockConnection, "pg_advisory_unlock");
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Intake retention could not take its lock", e);
        }
    }

    private Report deleteAll(Instant cutoff) {
        // core.organisation has no tenant data and no row-level security.
        List<UUID> orgIds = jdbc.queryForList("select id from core.organisation", UUID.class);
        Timestamp before = Timestamp.from(cutoff);
        int submissions = 0;
        int files = 0;
        int failed = 0;
        for (UUID orgId : orgIds) {
            try {
                int[] deleted = new int[2];
                OrgContext.run(orgId, () -> tx.executeWithoutResult(status -> {
                    deleted[1] = jdbc.update("""
                            delete from materials.intake_file where submission_id in
                                (select id from materials.intake_submission where created_at < ?)""", before);
                    deleted[0] = jdbc.update("delete from materials.intake_submission where created_at < ?", before);
                }));
                submissions += deleted[0];
                files += deleted[1];
            } catch (RuntimeException e) {
                failed++;
                log.error("Intake retention failed for organisation {}", orgId, e);
            }
        }
        log.info("Intake retention: {} submissions with {} files deleted (uploaded before {}), {} organisations failed",
                submissions, files, cutoff, failed);
        return new Report(false, submissions, files, failed);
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
