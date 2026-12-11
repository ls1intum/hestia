package de.tum.cit.hestia.assessment.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** The upload limit may not exceed the multipart limit, which would cut it silently. */
class UploadLimitTest {

    @Test
    void aLimitAboveTheMultipartLimitStopsTheStart() {
        assertThatThrownBy(() -> new UploadLimit(DataSize.ofMegabytes(150), DataSize.ofMegabytes(100)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("SPRING_SERVLET_MULTIPART_MAX_FILE_SIZE");
    }

    @Test
    void aLimitWithinTheMultipartLimitIsUsed() {
        UploadLimit limit = new UploadLimit(DataSize.ofMegabytes(50), DataSize.ofMegabytes(100));

        assertThat(limit.maxFileBytes()).isEqualTo(DataSize.ofMegabytes(50).toBytes());
        assertThat(limit.exceeds(DataSize.ofMegabytes(50).toBytes() + 1)).isTrue();
    }
}
