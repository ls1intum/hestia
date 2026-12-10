package de.tum.cit.hestia;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The time of the last complete backup as the gauge {@code hestia_backup_last_success_timestamp_seconds},
 * so central monitoring can alert when the daily backup stops. The backup container
 * (infra/compose.prod.yaml) writes the file {@code hestia.backup.status-file} with one ISO-8601 time
 * ({@code date -Iseconds}) after each complete run; the server sees only that file, not the backups.
 * A missing or unreadable file counts as 0 (never), so the alert fires. Without a configured file
 * (local runs, tests) there is no gauge.
 */
@Component
class BackupStatusMetrics implements MeterBinder {

    private final String statusFile;

    BackupStatusMetrics(@Value("${hestia.backup.status-file:}") String statusFile) {
        this.statusFile = statusFile;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        if (statusFile == null || statusFile.isBlank()) {
            return;
        }
        Gauge.builder("hestia.backup.last.success.timestamp", Path.of(statusFile), BackupStatusMetrics::lastSuccess)
                .description("Time of the last complete backup in Unix seconds; 0 if none is recorded")
                .baseUnit("seconds")
                .strongReference(true)
                .register(registry);
    }

    /** Unix seconds of the time in {@code file}; 0 if it is missing or holds no such time. */
    static double lastSuccess(Path file) {
        try {
            return OffsetDateTime.parse(Files.readString(file).trim()).toEpochSecond();
        } catch (IOException | DateTimeParseException e) {
            return 0;
        }
    }
}
