package de.tum.cit.hestia;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackupStatusMetricsTest {

    @TempDir Path dir;

    @Test
    void readsTheTimeTheBackupContainerWrites() throws Exception {
        Path file = Files.writeString(dir.resolve("last-success"), "2026-12-10T01:00:03+01:00\n");
        assertThat(BackupStatusMetrics.lastSuccess(file)).isEqualTo(1_796_860_803d);
    }

    @Test
    void aMissingOrBrokenFileCountsAsNever() throws Exception {
        assertThat(BackupStatusMetrics.lastSuccess(dir.resolve("last-success"))).isZero();
        assertThat(BackupStatusMetrics.lastSuccess(Files.writeString(dir.resolve("broken"), "yesterday"))).isZero();
    }

    @Test
    void theGaugeFollowsTheFile() throws Exception {
        Path file = dir.resolve("last-success");
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new BackupStatusMetrics(file.toString()).bindTo(registry);
        assertThat(registry.get("hestia.backup.last.success.timestamp").gauge().value()).isZero();

        Files.writeString(file, "2026-12-10T01:00:03+01:00\n");
        assertThat(registry.get("hestia.backup.last.success.timestamp").gauge().value()).isEqualTo(1_796_860_803d);
    }

    @Test
    void withoutAConfiguredFileThereIsNoGauge() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new BackupStatusMetrics("").bindTo(registry);
        assertThat(registry.find("hestia.backup.last.success.timestamp").gauge()).isNull();
    }
}
