package de.tum.cit.hestia.core.feedback;

import de.tum.cit.hestia.core.CurrentUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The feedback button of the three clients, under {@code /core/api/feedback}: every logged-in person
 * sends reports; only platform admins read and close them. The reporter gets no status view; an
 * answer goes by e-mail, if a contact e-mail was given.
 */
@RestController
@RequestMapping("/api/feedback")
class FeedbackController {

    private final FeedbackService service;
    private final CurrentUser currentUser;

    FeedbackController(FeedbackService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    /** The reporter learns only that the report arrived. */
    record SubmitResponse(UUID id) {}

    record FeedbackResponse(UUID id, Feedback.Kind kind, String text, Feedback.Tool tool, String page,
                            UUID courseId, String userAgent, String contactEmail, Feedback.Status status,
                            Instant createdAt) {

        static FeedbackResponse of(Feedback f) {
            return new FeedbackResponse(f.getId(), f.getKind(), f.getText(), f.getTool(), f.getPage(),
                    f.getCourseId(), f.getUserAgent(), f.getContactEmail(), f.getStatus(), f.getCreatedAt());
        }
    }

    record StatusRequest(Feedback.Status status) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    SubmitResponse submit(@RequestBody FeedbackService.NewFeedback request,
                          @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        return new SubmitResponse(service.submit(currentUser.userId(), request, userAgent).getId());
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    List<FeedbackResponse> list(@RequestParam(required = false) Feedback.Status status) {
        return service.list(status).stream().map(FeedbackResponse::of).toList();
    }

    /** Closing (DONE or REJECTED) removes the contact e-mail. */
    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    FeedbackResponse setStatus(@PathVariable UUID id, @RequestBody StatusRequest request) {
        return FeedbackResponse.of(service.setStatus(id, request.status()));
    }
}
