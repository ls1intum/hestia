package de.tum.cit.hestia.assessment.grading;

import de.tum.cit.hestia.assessment.error.ApiException;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.core.CurrentUser;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GradeService {

    private final GradeRepository grades;
    private final AIAnswerRepository answers;
    private final TaskBlockRepository tasks;
    private final Access access;
    private final CurrentUser currentUser;
    private final ExaminationRepository exams;

    public GradeService(GradeRepository grades, AIAnswerRepository answers,
                        TaskBlockRepository tasks, Access access, CurrentUser currentUser,
                        ExaminationRepository exams) {
        this.exams = exams;
        this.currentUser = currentUser;
        this.grades = grades;
        this.answers = answers;
        this.tasks = tasks;
        this.access = access;
    }

    /** Upsert the grade for the task's current answer under the same lock used by answer replacement. */
    @Transactional
    public Grade upsert(String rawTaskId, BigDecimal score, boolean autoGraded) {
        UUID taskId = Access.id(rawTaskId);
        TaskBlock task = tasks.findByIdForUpdate(taskId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Task not found"));
        Examination exam = access.requireExaminationForWrite(task.getExamId());
        if (!"grading".equals(exam.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                "Grades can only be changed while the exam is being graded.");
        }

        AIAnswer answer = answers.findByTaskId(taskId)
            .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT,
                "The task has no AI answer to grade."));
        Grade grade = grades.findByAnswerId(answer.getId()).orElseGet(Grade::new);
        grade.setAnswer(answer);
        grade.setScore(score);
        grade.setAutoGraded(autoGraded);
        grade.setGradedBy(currentUser.userId());
        return grades.save(grade);
    }

    /**
     * Record the AI judge's grade for {@code answerId} from grading run {@code runId}, under the same
     * task lock as {@link #upsert}. Writes nothing (and returns false) if the exam left
     * {@code grading}, the run no longer holds the exam (a later run took over: its grade wins), the
     * answer was replaced meanwhile, or a person already graded it: a teacher's grade always wins.
     */
    @Transactional
    public boolean recordAiGrade(UUID taskId, UUID answerId, UUID runId, BigDecimal score, String rationale,
                                 String graderModel) {
        TaskBlock task = tasks.findByIdForUpdate(taskId).orElse(null);
        if (task == null) return false;
        // Checked while the task lock is held: a run that takes over grades this task only after it.
        if (!exams.aiGradingStillCurrent(task.getExamId(), runId)) return false;
        AIAnswer answer = answers.findByTaskId(taskId).orElse(null);
        if (answer == null || !answer.getId().equals(answerId)) return false;

        Optional<Grade> existing = grades.findByAnswerId(answerId);
        if (existing.isPresent() && !existing.get().isAutoGraded()) return false;
        Grade grade = existing.orElseGet(Grade::new);
        grade.setAnswer(answer);
        grade.setScore(score);
        grade.setAutoGraded(true);
        grade.setGradedBy(null);
        grade.setRationale(rationale);
        grade.setGraderModel(graderModel);
        grades.save(grade);
        return true;
    }
}
