package de.tum.cit.hestia.core.feedback;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface FeedbackRepository extends JpaRepository<Feedback, UUID> {

    long countByUserIdAndCreatedAtAfter(UUID userId, Instant since);

    List<Feedback> findAllByOrderByCreatedAtDesc();

    List<Feedback> findByStatusOrderByCreatedAtDesc(Feedback.Status status);
}
