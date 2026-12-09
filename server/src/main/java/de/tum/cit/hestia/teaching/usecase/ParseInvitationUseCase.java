package de.tum.cit.hestia.teaching.usecase;

import de.tum.cit.hestia.teaching.dto.InvitationDetailsDto;
import de.tum.cit.hestia.teaching.service.LlmService;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;

/**
 * Reads a pasted invitation (e-mail) and returns what it states about the session, so the wizard can
 * fill in its first step. The model's answer is checked field by field: a value in the wrong format
 * is dropped (null) instead of being shown to the lecturer as if the invitation had said it.
 */
@Component
public class ParseInvitationUseCase {

    /** Longest invitation sent to the model; longer text is cut (quoted threads, signatures). */
    public static final int MAX_INVITATION_CHARS = 20_000;

    static final Set<String> SESSION_TYPES = Set.of("lecture", "workshop", "exercise", "seminar", "practical", "other");
    static final int MAX_DURATION = 600;
    static final int MAX_PARTICIPANTS = 500;

    private final LlmService llmService;

    public ParseInvitationUseCase(LlmService llmService) {
        this.llmService = llmService;
    }

    public InvitationDetailsDto execute(String invitation) {
        String text = invitation.length() > MAX_INVITATION_CHARS ? invitation.substring(0, MAX_INVITATION_CHARS) : invitation;
        InvitationDetailsDto raw = llmService.parseInvitation(text, LocalDate.now().toString());
        return clean(raw);
    }

    /** Keeps only values in the expected format and derives the duration from the times. */
    static InvitationDetailsDto clean(InvitationDetailsDto raw) {
        if (raw == null) {
            return new InvitationDetailsDto(null, null, null, null, null, null, null, null, null, null);
        }
        String start = time(raw.startTime());
        String end = time(raw.endTime());
        Integer duration = null;
        if (start != null && end != null) {
            int minutes = LocalTime.parse(end).toSecondOfDay() / 60 - LocalTime.parse(start).toSecondOfDay() / 60;
            if (minutes > 0 && minutes <= MAX_DURATION) {
                duration = minutes;
            } else {
                // An end before the start (or a whole day) is no time range the form can show
                end = null;
            }
        }
        if (duration == null && raw.duration() != null && raw.duration() > 0 && raw.duration() <= MAX_DURATION) {
            duration = raw.duration();
        }
        Integer participants = raw.participants() != null && raw.participants() > 0
                ? Math.min(raw.participants(), MAX_PARTICIPANTS) : null;
        String type = raw.sessionType() == null ? null : raw.sessionType().trim().toLowerCase(Locale.ROOT);
        return new InvitationDetailsDto(
                text(raw.title(), 200),
                type != null && SESSION_TYPES.contains(type) ? type : null,
                date(raw.date()),
                start,
                end,
                duration,
                participants,
                text(raw.studentBackground(), 200),
                text(raw.location(), 200),
                text(raw.notes(), 3_000));
    }

    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.trim().equalsIgnoreCase("null")) return null;
        String trimmed = value.trim();
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    private static String time(String value) {
        if (value == null) return null;
        String v = value.trim().replace('.', ':');
        if (v.matches("\\d:\\d{2}")) v = "0" + v;
        try {
            return LocalTime.parse(v).toString().substring(0, 5);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String date(String value) {
        if (value == null) return null;
        try {
            return LocalDate.parse(value.trim()).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
