package de.tum.cit.hestia.teaching.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.OffsetDateTime;

/**
 * Lightweight summary used on the sessions dashboard (list view).
 * Does NOT include the full blocks / session JSON to keep the response lean.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SessionSummaryDto(
        String id,
        String title,
        String status,
        String currentStep,
        String courseId,
        boolean personalCourse,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ssXXX") OffsetDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ssXXX") OffsetDateTime updatedAt,
        int openReviews
) {}
