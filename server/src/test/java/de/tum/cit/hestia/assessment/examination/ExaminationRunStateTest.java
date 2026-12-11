package de.tum.cit.hestia.assessment.examination;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** The run state the exam reports matches the guards of the claim SQL in ExaminationRepository. */
class ExaminationRunStateTest {

    @Test
    void aiGradingRunsOnlyWhileTheExamIsGradedAndTheRunIsFresh() {
        OffsetDateTime now = OffsetDateTime.now();
        Examination exam = new Examination();
        exam.setStatus("grading");
        assertThat(exam.aiGradingRunning(now)).isFalse();

        ReflectionTestUtils.setField(exam, "aiGradeStartedAt", now.minusMinutes(5));
        assertThat(exam.aiGradingRunning(now)).isTrue();

        // A re-solve or a finish moves the exam out of grading: the run's lock no longer counts.
        exam.setStatus("evaluating");
        assertThat(exam.aiGradingRunning(now)).isFalse();
        exam.setStatus("finished");
        assertThat(exam.aiGradingRunning(now)).isFalse();

        exam.setStatus("grading");
        ReflectionTestUtils.setField(exam, "aiGradeStartedAt",
            now.minus(Examination.AI_GRADING_STALE_AFTER).minusMinutes(1));
        assertThat(exam.aiGradingRunning(now)).isFalse();
    }
}
