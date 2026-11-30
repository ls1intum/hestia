package de.tum.cit.hestia.core.feedback;

import de.tum.cit.hestia.core.OrgScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A wish or bug report sent with the feedback button, with the context it was sent from. */
@Entity
@Table(schema = "core", name = "feedback")
class Feedback extends OrgScoped {

    enum Kind { WISH, BUG }

    enum Tool { EXAMLENSE, LEARNINGGOALHUB, WORKSHOPPER }

    enum Status { NEW, DONE, REJECTED }

    @Id
    private UUID id = UUID.randomUUID();

    /** Null once the account was deleted. */
    @Column(name = "user_id", updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Kind kind;

    @Column(nullable = false, updatable = false)
    private String text;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Tool tool;

    @Column(updatable = false)
    private String page;

    @Column(name = "course_id", updatable = false)
    private UUID courseId;

    @Column(name = "user_agent", updatable = false)
    private String userAgent;

    @Column(name = "contact_email")
    private String contactEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.NEW;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Feedback() {}

    Feedback(UUID userId, Kind kind, String text, Tool tool, String page, UUID courseId, String userAgent,
             String contactEmail, Instant now) {
        this.userId = userId;
        this.kind = kind;
        this.text = text;
        this.tool = tool;
        this.page = page;
        this.courseId = courseId;
        this.userAgent = userAgent;
        this.contactEmail = contactEmail;
        this.createdAt = now;
    }

    /** Closing a report removes the contact e-mail: it was given only for the answer. */
    void setStatus(Status status) {
        this.status = status;
        if (status != Status.NEW) {
            this.contactEmail = null;
        }
    }

    UUID getId() {
        return id;
    }

    Kind getKind() {
        return kind;
    }

    String getText() {
        return text;
    }

    Tool getTool() {
        return tool;
    }

    String getPage() {
        return page;
    }

    UUID getCourseId() {
        return courseId;
    }

    String getUserAgent() {
        return userAgent;
    }

    String getContactEmail() {
        return contactEmail;
    }

    Status getStatus() {
        return status;
    }

    Instant getCreatedAt() {
        return createdAt;
    }
}
