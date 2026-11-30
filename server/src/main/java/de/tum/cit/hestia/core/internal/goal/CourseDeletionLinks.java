package de.tum.cit.hestia.core.internal.goal;

import de.tum.cit.hestia.core.spi.AlignmentTarget;
import java.util.Collection;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes the alignment links of the objects of a course that is being deleted, without a role
 * check: only for the course deletion in {@code core.internal.course}, which has done its own
 * checks (or runs without a logged-in user for an inactive account). Domain modules cannot reach
 * this class; they remove links through {@link de.tum.cit.hestia.core.AlignmentApi}, which checks.
 */
@Component
public class CourseDeletionLinks {

    private final AlignmentLinkRepository links;

    CourseDeletionLinks(AlignmentLinkRepository links) {
        this.links = links;
    }

    /** Must run inside the deleting transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void unlinkAll(Collection<AlignmentTarget> targets) {
        for (AlignmentTarget t : targets) {
            links.deleteTarget(t.module(), t.targetType(), t.targetId());
        }
    }
}
