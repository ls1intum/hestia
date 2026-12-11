package de.tum.cit.hestia.assessment.examination;

import java.util.Collection;
import java.util.List;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ExaminationRepository extends JpaRepository<Examination, UUID> {

    List<Examination> findByCourseIdInOrderByCreatedAtDesc(Collection<UUID> courseIds);

    // --- Targeted control-plane updates (touch only the named columns) ---
    // Access is verified up-front in the services before these run (they also
    // run on background threads, filtered by organisation like every query), so these filter by
    // id only. Each runs in its own transaction so it commits independently
    // (matching the previous fire-and-forget PostgREST update semantics).

    @Modifying
    @Transactional
    @Query("update Examination e set e.parsePhase = :phase where e.id = :id")
    int updateParsePhase(@Param("id") UUID id, @Param("phase") String phase);

    @Modifying
    @Transactional
    @Query("update Examination e set e.parserModel = :model where e.id = :id")
    int updateParserModel(@Param("id") UUID id, @Param("model") String model);

    @Modifying
    @Transactional
    @Query("update Examination e set e.status = 'failed', e.parseError = :error, e.parsePhase = null where e.id = :id")
    int markParseFailed(@Param("id") UUID id, @Param("error") String error);

    @Modifying
    @Transactional
    @Query("update Examination e set e.status = :status where e.id = :id")
    int updateStatus(@Param("id") UUID id, @Param("status") String status);

    /**
     * Flip status only if it is still {@code from} — a compare-and-set so a
     * background finalize can't resurrect an exam the user cancelled mid-flight.
     * Returns the number of rows changed (0 when the exam already moved on).
     */
    @Modifying
    @Transactional
    @Query("update Examination e set e.status = :to where e.id = :id and e.status = :from")
    int updateStatusIfCurrent(@Param("id") UUID id, @Param("from") String from, @Param("to") String to);

    /**
     * User cancellation of a mid-parse exam: revert to {@code failed} with the
     * cancel message so the editor offers a re-parse — there is no completed
     * structure worth preserving.
     */
    @Modifying
    @Transactional
    @Query("update Examination e set e.status = 'failed', e.parseError = :error, e.parsePhase = null "
        + "where e.id = :id and e.status = 'parsing'")
    int cancelParsing(@Param("id") UUID id, @Param("error") String error);

    /**
     * User cancellation of a mid-solve exam: revert to {@code ready}, not
     * {@code failed} — the parsed/edited structure is intact, so a deliberate
     * cancel belongs back in the editor rather than in an error state. Leaving
     * {@code evaluating} is also what locks out the running solve job, whose
     * finalize is CAS'd on {@code evaluating}.
     */
    @Modifying
    @Transactional
    @Query("update Examination e set e.status = 'ready', e.parseError = null, e.parsePhase = null "
        + "where e.id = :id and e.status = 'evaluating'")
    int cancelEvaluating(@Param("id") UUID id);

    /**
     * Start (or retry) evaluation. Compare-and-set on the eligible statuses: a
     * fresh send is already {@code evaluating} (the client flips it up front) and
     * a retry starts from {@code failed}. Crucially this is NOT unconditional — a
     * cancel reverts to {@code ready}, so a stale fire-and-forget dispatch landing
     * here after the cancel matches no row and the caller bails, instead of
     * resurrecting the exam and wiping its answers.
     */
    @Modifying
    @Transactional
    @Query("update Examination e set e.status = 'evaluating', e.parseError = null, e.solverModel = :solverModel "
        + "where e.id = :id and e.status in ('evaluating', 'failed')")
    int startEvaluating(@Param("id") UUID id, @Param("solverModel") String solverModel);

    // --- Model solution. Native updates: the columns are read-only on the entity (see Examination). ---

    /**
     * Record a newly uploaded solution; it has not been read yet, and a read still running loses its
     * claim. 0 while an AI grading run that started after {@code gradeCutoff} holds the exam: its
     * judge compares against the reference answers of the current solution.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set solution_file_url = :url, "
        + "solution_status = null, solution_error = null, solution_run_id = null, solution_started_at = null "
        + "where id = :id and " + NO_LIVE_AI_GRADING)
    int setSolutionFile(@Param("id") UUID id, @Param("url") String url,
                        @Param("gradeCutoff") OffsetDateTime gradeCutoff);

    /**
     * Start reading the solution as run {@code runId}, unless a read is already running; a read that
     * started before {@code cutoff} never finished and is taken over (pass {@code now} to take over any
     * running read). 0 when another read runs, or while an AI grading run that started after
     * {@code gradeCutoff} holds the exam.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set solution_status = 'parsing', "
        + "solution_error = null, solution_run_id = :runId, solution_started_at = :now "
        + "where id = :id and solution_file_url is not null and (solution_status is distinct from 'parsing' "
        + "or solution_started_at is null or solution_started_at < :cutoff) and " + NO_LIVE_AI_GRADING)
    int startSolutionParsing(@Param("id") UUID id, @Param("runId") UUID runId, @Param("now") OffsetDateTime now,
                             @Param("cutoff") OffsetDateTime cutoff, @Param("gradeCutoff") OffsetDateTime gradeCutoff);

    /** No AI grading run that started after {@code :gradeCutoff} holds the exam while it is being graded. */
    String NO_LIVE_AI_GRADING = "(status is distinct from 'grading' or ai_grade_started_at is null "
        + "or ai_grade_started_at < :gradeCutoff)";

    /**
     * Finish read {@code runId}: {@code done} or {@code failed} with a user-facing error. Matches nothing
     * once a new upload or a later read took over.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set solution_status = :status, "
        + "solution_error = :error, solution_started_at = null "
        + "where id = :id and solution_status = 'parsing' and solution_run_id = :runId")
    int finishSolutionParsing(@Param("id") UUID id, @Param("runId") UUID runId,
                              @Param("status") String status, @Param("error") String error);

    /**
     * Renew the lease of read {@code runId} before each model call, so a long read is never taken for
     * one that never finished. 0 once a new upload or a later read took over.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set solution_started_at = :now "
        + "where id = :id and solution_status = 'parsing' and solution_run_id = :runId")
    int renewSolutionParsing(@Param("id") UUID id, @Param("runId") UUID runId, @Param("now") OffsetDateTime now);

    /** Undo claim {@code runId} that never started reading: back to the state it replaced. */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set solution_status = :status, "
        + "solution_error = :error, solution_run_id = null, solution_started_at = null "
        + "where id = :id and solution_status = 'parsing' and solution_run_id = :runId")
    int undoSolutionParsing(@Param("id") UUID id, @Param("runId") UUID runId,
                            @Param("status") String status, @Param("error") String error);

    /**
     * Let AI grading run {@code runId} hold the exam while it is being graded; a run that started
     * before {@code cutoff} never finished and is taken over. 0 when another run holds it, or while a
     * solution read that started after {@code readCutoff} is still writing the reference answers.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set ai_grade_run_id = :runId, "
        + "ai_grade_started_at = :now where id = :id and status = 'grading' "
        + "and (ai_grade_started_at is null or ai_grade_started_at < :cutoff) "
        + "and (solution_status is distinct from 'parsing' or solution_started_at is null "
        + "or solution_started_at < :readCutoff)")
    int acquireAiGrading(@Param("id") UUID id, @Param("runId") UUID runId, @Param("now") OffsetDateTime now,
                         @Param("cutoff") OffsetDateTime cutoff, @Param("readCutoff") OffsetDateTime readCutoff);

    /**
     * Drop whatever AI grading run holds the exam: a re-solve replaces the answers it grades, and
     * the grading after the new solve must not wait for the old run to go stale. The old run notices
     * at its next task ({@link #aiGradingStillCurrent}) and its release then matches nothing.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set ai_grade_run_id = null, "
        + "ai_grade_started_at = null where id = :id")
    int clearAiGrading(@Param("id") UUID id);

    /**
     * Renew the lease of grading run {@code runId} before each task, so a long run is never taken for
     * one that never finished. 0 once the exam left {@code grading} or another run holds it: the run
     * then stops.
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set ai_grade_started_at = :now "
        + "where id = :id and status = 'grading' and ai_grade_run_id = :runId")
    int renewAiGrading(@Param("id") UUID id, @Param("runId") UUID runId, @Param("now") OffsetDateTime now);

    /** Release the exam if AI grading run {@code runId} still holds it. */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.exams set ai_grade_run_id = null, "
        + "ai_grade_started_at = null where id = :id and ai_grade_run_id = :runId")
    int releaseAiGrading(@Param("id") UUID id, @Param("runId") UUID runId);

    /** Whether run {@code runId} still holds the exam and the exam is still being graded. */
    @Query(nativeQuery = true, value = "select count(*) > 0 from assessment.exams "
        + "where id = :id and status = 'grading' and ai_grade_run_id = :runId")
    boolean aiGradingStillCurrent(@Param("id") UUID id, @Param("runId") UUID runId);

    // Only mark failed while still evaluating, so a user cancel (which reverts the
    // exam to `ready`) isn't clobbered back to failed by a late sweep.
    @Modifying
    @Transactional
    @Query("update Examination e set e.status = 'failed', e.parseError = :error "
        + "where e.id = :id and e.status = 'evaluating'")
    int markSolveFailed(@Param("id") UUID id, @Param("error") String error);
}
