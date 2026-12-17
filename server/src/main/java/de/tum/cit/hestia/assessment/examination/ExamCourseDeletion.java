package de.tum.cit.hestia.assessment.examination;

import de.tum.cit.hestia.assessment.lgh.TaskGoalLinks;
import de.tum.cit.hestia.assessment.storage.StorageService;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.core.DomainModule;
import de.tum.cit.hestia.core.OrgContext;
import de.tum.cit.hestia.core.spi.AlignmentTarget;
import de.tum.cit.hestia.core.spi.CourseDeletion;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A deleted course takes its exams along (the database cascades them). Before that, core removes
 * the links of their tasks (they may point at goals of other courses), and after the commit the
 * exams' source PDFs, model solutions and figure objects are deleted from storage, best effort, as
 * {@code DELETE /api/exams/{id}} does for one exam.
 */
@Component
class ExamCourseDeletion implements CourseDeletion {

    private static final Logger log = LoggerFactory.getLogger(ExamCourseDeletion.class);

    private final ExaminationRepository exams;
    private final TaskBlockRepository taskRepository;
    private final StorageService storage;

    ExamCourseDeletion(ExaminationRepository exams, TaskBlockRepository taskRepository, StorageService storage) {
        this.exams = exams;
        this.taskRepository = taskRepository;
        this.storage = storage;
    }

    @Override
    public Collection<AlignmentTarget> alignmentTargets(UUID courseId) {
        List<AlignmentTarget> targets = new ArrayList<>();
        for (Examination exam : exams.findByCourseIdInOrderByCreatedAtDesc(List.of(courseId))) {
            taskRepository.findByExamIdOrderByPositionAsc(exam.getId()).forEach(t -> targets.add(
                new AlignmentTarget(DomainModule.ASSESSMENT, TaskGoalLinks.TARGET_TYPE, t.getId().toString())));
        }
        return targets;
    }

    @Override
    public void beforeCourseDeleted(UUID courseId) {
        List<Examination> doomed = exams.findByCourseIdInOrderByCreatedAtDesc(List.of(courseId));
        if (doomed.isEmpty()) {
            return;
        }
        UUID orgId = OrgContext.require();
        List<String> pdfs = doomed.stream()
                .flatMap(e -> java.util.stream.Stream.of(e.getSourceFileUrl(), e.getSolutionFileUrl()))
                .filter(p -> p != null && !p.isBlank()).toList();
        List<String> figurePrefixes = doomed.stream().map(e -> orgId + "/" + e.getId()).toList();
        Runnable deleteFiles = () -> {
            pdfs.forEach(path -> bestEffort(() -> storage.delete("exam-pdfs", path), path));
            figurePrefixes.forEach(prefix -> bestEffort(() -> storage.deletePrefix("exam-figures", prefix), prefix));
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteFiles.run();
                }
            });
        } else {
            deleteFiles.run();
        }
    }

    private static void bestEffort(Runnable action, String what) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("Could not delete stored file(s) {} of a deleted course: {}", what, e.getMessage());
        }
    }
}
