package de.tum.cit.hestia.core.spi;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Called by {@code CourseApi.delete} inside its transaction, after the owner check and before the
 * course row goes, and when an inactive user's own courses are deleted (without a logged-in user).
 * The database removes a module's rows of the course by cascade; a module implements this for what
 * the cascade cannot reach: stored files (delete them after the commit, e.g. with a
 * {@code TransactionSynchronization}) and alignment links of its objects to goals of other courses
 * ({@link #alignmentTargets}). Throwing aborts the deletion.
 */
public interface CourseDeletion {

    /**
     * The module's objects in the course whose alignment links must go with it. {@code core} removes
     * all their links, also those to goals of other courses, before {@link #beforeCourseDeleted}
     * runs; the deletion's own checks cover this, so no role in those other courses is needed.
     */
    default Collection<AlignmentTarget> alignmentTargets(UUID courseId) {
        return List.of();
    }

    void beforeCourseDeleted(UUID courseId);
}
