package de.tum.cit.hestia.assessment.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

/**
 * The upload limit of this module, set once for the whole platform in
 * {@code hestia.uploads.max-file-size}. The server-wide multipart limit is sized for the largest
 * request of any module; a file above this limit is answered as Spring's multipart limit would:
 * with {@link MaxUploadSizeExceededException}, which the container turns into 413.
 */
@Component
public class UploadLimit {

    private final long maxFileBytes;

    public UploadLimit(@Value("${hestia.uploads.max-file-size:50MB}") DataSize maxFileSize) {
        this.maxFileBytes = maxFileSize.toBytes();
    }

    public long maxFileBytes() {
        return maxFileBytes;
    }

    public void check(MultipartFile file) {
        if (file.getSize() > maxFileBytes) {
            throw new MaxUploadSizeExceededException(maxFileBytes);
        }
    }

    public boolean exceeds(long bytes) {
        return bytes > maxFileBytes;
    }
}
