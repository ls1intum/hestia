package de.tum.cit.hestia.assessment.user;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** Response shapes for identity. */
public final class UserDtos {

    private UserDtos() {}

    @Schema(description = "The logged-in user, plus their remaining LLM quota.")
    public record MeResponse(
        UUID id,
        String display_name,
        @Schema(description = "Platform admin: may open the parse-metrics dashboard.")
        boolean is_admin,
        QuotaResponse quota,
        @Schema(description = "Largest file one upload may hold, in bytes (hestia.uploads.max-file-size).")
        long max_upload_bytes
    ) {}

    @Schema(description = "Remaining LLM jobs in the current window, per kind.")
    /** A limit of 0 means no limit; the used counts are the last 24 hours. */
    public record QuotaResponse(int parse_remaining, int parse_limit, int solve_remaining, int solve_limit,
                                int parse_used, int solve_used) {}
}
