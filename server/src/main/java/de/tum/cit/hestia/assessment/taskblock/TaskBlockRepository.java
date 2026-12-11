package de.tum.cit.hestia.assessment.taskblock;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TaskBlockRepository extends JpaRepository<TaskBlock, UUID> {
    List<TaskBlock> findByExamIdOrderByPositionAsc(UUID examId);
    List<TaskBlock> findBySectionIdOrderByPositionAsc(UUID sectionId);
    List<TaskBlock> findByExamIdAndSectionIdOrderByPositionAsc(UUID examId, UUID sectionId);
    List<TaskBlock> findByExamIdAndSectionIdIsNullOrderByPositionAsc(UUID examId);
    long countByExamId(UUID examId);

    /** Bulk load for dashboard progress aggregation across many exams (avoids N+1). */
    List<TaskBlock> findByExamIdIn(List<UUID> examIds);

    /** Serialize answer replacement and grading for one task. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TaskBlock t where t.id = :id")
    Optional<TaskBlock> findByIdForUpdate(@Param("id") UUID id);

    /** Lock a replacement batch in stable order so overlapping batches cannot deadlock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TaskBlock t where t.id in :ids order by t.id")
    List<TaskBlock> findAllByIdInForUpdate(@Param("ids") List<UUID> ids);

    /**
     * Set one task's reference answer from solution read {@code runId}. Matches nothing if the task
     * left the exam meanwhile, or if the read no longer owns the exam (a new upload or a later read).
     */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "update assessment.tasks set reference_answer = :answer "
        + "where id = :id and exam_id = :examId and exists (select 1 from assessment.exams e "
        + "where e.id = :examId and e.solution_status = 'parsing' and e.solution_run_id = :runId)")
    int updateReferenceAnswer(@Param("id") UUID id, @Param("examId") UUID examId,
                              @Param("runId") UUID runId, @Param("answer") String answer);

    @Transactional
    void deleteByExamIdAndSectionId(UUID examId, UUID sectionId);

    /** Used by the parse persister to clear a previous parse's tasks before re-inserting. */
    @Transactional
    void deleteByExamId(UUID examId);

    // Position-shift for add-with-shift inserts (mirrors shift_and_insert_task).
    @Modifying
    @Transactional
    @Query("update TaskBlock t set t.position = t.position + 1 "
        + "where t.examId = :examId and t.sectionId = :sectionId and t.position >= :fromPos")
    int shiftTaskBlocksInSection(@Param("examId") UUID examId, @Param("sectionId") UUID sectionId, @Param("fromPos") int fromPos);

    @Modifying
    @Transactional
    @Query("update TaskBlock t set t.position = t.position + 1 "
        + "where t.examId = :examId and t.sectionId is null and t.position >= :fromPos")
    int shiftTaskBlocksNullSection(@Param("examId") UUID examId, @Param("fromPos") int fromPos);
}
