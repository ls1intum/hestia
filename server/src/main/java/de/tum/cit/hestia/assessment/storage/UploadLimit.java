package de.tum.cit.hestia.assessment.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

/**
 * The document upload limit, set for the platform in {@code hestia.uploads.max-file-size} (Workshopper
 * checks the same property). The server-wide multipart limit is sized for the largest request of any
 * module; a file above this limit is answered as Spring's multipart limit would: with
 * {@link MaxUploadSizeExceededException}, which the container turns into 413. A limit above the
 * multipart one would be cut silently by the container, so the server refuses to start with one.
 */
@Component
public class UploadLimit {

    private final long maxFileBytes;

    public UploadLimit(@Value("${hestia.uploads.max-file-size:50MB}") DataSize maxFileSize,
                       @Value("${spring.servlet.multipart.max-file-size:1MB}") DataSize multipartMax) {
        if (maxFileSize.toBytes() > multipartMax.toBytes()) {
            throw new IllegalStateException("hestia.uploads.max-file-size (" + maxFileSize
                + ") exceeds spring.servlet.multipart.max-file-size (" + multipartMax
                + "); raise the multipart limit too (SPRING_SERVLET_MULTIPART_MAX_FILE_SIZE)");
        }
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
