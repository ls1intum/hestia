package de.tum.cit.hestia.core.feedback;

import de.tum.cit.hestia.core.OrgContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Stores feedback reports (limited per person and day) and lets platform admins triage them. */
@Service
class FeedbackService {

    static final int MAX_TEXT_CHARS = 5000;
    private static final int MAX_PAGE_CHARS = 500;
    private static final int MAX_USER_AGENT_CHARS = 500;
    private static final int MAX_EMAIL_CHARS = 254;
    /** No {@code ? & = %}: the address ends up in the admins' {@code mailto:} link. */
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    /** {@code courseId} is context only: a value that is not a course id is dropped, not refused. */
    record NewFeedback(Feedback.Kind kind, String text, Feedback.Tool tool, String page, String courseId,
                       String contactEmail) {}

    private final FeedbackRepository reports;
    private final JdbcTemplate jdbc;
    private final Clock clock = Clock.systemUTC();
    private final int maxPerDay;

    FeedbackService(FeedbackRepository reports, JdbcTemplate jdbc,
                    @Value("${hestia.feedback.max-per-day:20}") int maxPerDay) {
        this.reports = reports;
        this.jdbc = jdbc;
        this.maxPerDay = maxPerDay;
    }

    @Transactional
    Feedback submit(UUID userId, NewFeedback request, String userAgent) {
        if (request.kind() == null || request.tool() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kind and tool are required");
        }
        String text = blankToNull(request.text());
        if (text == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Text is required");
        }
        if (text.length() > MAX_TEXT_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Text is too long");
        }
        String email = blankToNull(request.contactEmail());
        if (email != null && (email.length() > MAX_EMAIL_CHARS || !EMAIL.matcher(email).matches())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Contact e-mail is not valid");
        }

        // Parallel reports of the same person wait here, so counting and inserting cannot interleave.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { },
                "feedback:" + OrgContext.require() + ":" + userId);
        Instant now = clock.instant();
        if (reports.countByUserIdAndCreatedAtAfter(userId, now.minus(Duration.ofDays(1))) >= maxPerDay) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "At most " + maxPerDay + " reports per day; please try again tomorrow");
        }
        return reports.save(new Feedback(userId, request.kind(), text, request.tool(), page(request.page()),
                courseId(request.courseId()), truncate(blankToNull(userAgent), MAX_USER_AGENT_CHARS), email, now));
    }

    @Transactional(readOnly = true)
    List<Feedback> list(Feedback.Status status) {
        return status == null ? reports.findAllByOrderByCreatedAtDesc()
                : reports.findByStatusOrderByCreatedAtDesc(status);
    }

    @Transactional
    Feedback setStatus(UUID id, Feedback.Status status) {
        if (status == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status is required");
        }
        Feedback report = reports.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such report"));
        report.setStatus(status);
        return report;
    }

    /** The client route only: a query string or fragment may carry more than the page. */
    private static String page(String raw) {
        String page = blankToNull(raw);
        if (page == null) {
            return null;
        }
        int cut = indexOfAny(page, '?', '#');
        return truncate(blankToNull(cut < 0 ? page : page.substring(0, cut)), MAX_PAGE_CHARS);
    }

    private static UUID courseId(String raw) {
        try {
            return raw == null || raw.isBlank() ? null : UUID.fromString(raw.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static int indexOfAny(String s, char a, char b) {
        int i = s.indexOf(a);
        int j = s.indexOf(b);
        return i < 0 ? j : j < 0 ? i : Math.min(i, j);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
