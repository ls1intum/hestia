package de.tum.cit.hestia.assessment.solution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.tum.cit.hestia.assessment.AbstractIntegrationTest;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.grading.Grade;
import de.tum.cit.hestia.assessment.grading.GradeRepository;
import de.tum.cit.hestia.assessment.grading.GradeService;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The model-solution upload, the start of its read and the start of AI grading against the real
 * schema (V20): only someone who may change the exam can use them, and the solution columns survive
 * whole-entity saves of the exam.
 */
@AutoConfigureMockMvc
class SolutionGradingIT extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ExaminationRepository exams;
    @Autowired TaskBlockRepository tasks;
    @Autowired AIAnswerRepository answers;
    @Autowired GradeRepository grades;
    @Autowired GradeService gradeService;

    private static final String API = "/examlense/api/exams/";

    private Examination examination(String status) {
        Examination e = new Examination();
        e.setCreatedBy(userId("alice"));
        e.setCourseId(courseOf("alice"));
        e.setSource("pdf");
        e.setStatus(status);
        return exams.save(e);
    }

    private static MockMultipartFile pdf() {
        return new MockMultipartFile("file", "solution.pdf", "application/pdf", "%PDF-1.4 solution".getBytes());
    }

    @Test
    void theOwnerUploadsASolutionAndItSurvivesAnExamSave() throws Exception {
        Examination exam = examination("parsing");

        String path = com.jayway.jsonpath.JsonPath.read(
            mvc.perform(multipart(API + exam.getId() + "/solution").file(pdf()).with(as("alice")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.storage_path");
        assertThat(path).startsWith(orgId() + "/" + exam.getId() + "-solution-").endsWith(".pdf");

        // A whole-entity save (here: the editor's PATCH) must not wipe the solution columns.
        mvc.perform(patch(API + exam.getId()).with(as("alice"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Renamed\"}"))
            .andExpect(status().isOk());
        mvc.perform(get(API + exam.getId()).with(as("alice")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.solution_file_url").value(path))
            .andExpect(jsonPath("$.solution_status").doesNotExist());
    }

    @Test
    void aViewerOfTheCourseCannotUploadOrReadOrGrade() throws Exception {
        java.util.UUID course = runAs("alice", () -> courseApi.create("Algorithms").id());
        userId("viewer");
        mvc.perform(put("/core/api/courses/" + course + "/members").with(as("alice"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"viewer\",\"role\":\"VIEWER\"}"))
            .andExpect(status().isOk());
        Examination exam = examination("grading");
        exam.setCourseId(course);
        exam = exams.save(exam);
        exams.setSolutionFile(exam.getId(), orgId() + "/" + exam.getId() + "-solution.pdf", OffsetDateTime.now());

        mvc.perform(get(API + exam.getId()).with(as("viewer")))
            .andExpect(status().isOk());
        mvc.perform(multipart(API + exam.getId() + "/solution").file(pdf()).with(as("viewer")))
            .andExpect(status().isForbidden());
        mvc.perform(post(API + exam.getId() + "/solution/parse").with(as("viewer")))
            .andExpect(status().isForbidden());
        mvc.perform(post(API + exam.getId() + "/ai-grade").with(as("viewer")))
            .andExpect(status().isForbidden());
        assertThat(exams.findById(exam.getId()).orElseThrow().getSolutionStatus()).isNull();
    }

    @Test
    void noSolutionIsUploadedOrReadWhileAiGradingRuns() throws Exception {
        Examination exam = examination("grading");
        TaskBlock task = new TaskBlock();
        task.setExamId(exam.getId());
        task.setPosition(0);
        task.setType("text");
        tasks.save(task);
        String path = orgId() + "/" + exam.getId() + "-solution.pdf";
        OffsetDateTime now = OffsetDateTime.now();
        exams.setSolutionFile(exam.getId(), path, now);
        assertThat(exams.acquireAiGrading(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.AI_GRADING_STALE_AFTER), now.minus(Examination.SOLUTION_READ_STALE_AFTER)))
            .isEqualTo(1);

        mvc.perform(multipart(API + exam.getId() + "/solution").file(pdf()).with(as("alice")))
            .andExpect(status().isConflict());
        mvc.perform(post(API + exam.getId() + "/solution/parse").with(as("alice")))
            .andExpect(status().isConflict());
        // The claim itself refuses, not only the services in front of it ...
        assertThat(exams.startSolutionParsing(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.SOLUTION_READ_STALE_AFTER), now.minus(Examination.AI_GRADING_STALE_AFTER))).isZero();
        assertThat(exams.setSolutionFile(exam.getId(), path, now.minus(Examination.AI_GRADING_STALE_AFTER))).isZero();
        // ... until the grading run is stale.
        OffsetDateTime later = now.plusHours(2);
        assertThat(exams.startSolutionParsing(exam.getId(), java.util.UUID.randomUUID(), later,
            later.minus(Examination.SOLUTION_READ_STALE_AFTER), later.minus(Examination.AI_GRADING_STALE_AFTER)))
            .isEqualTo(1);
    }

    @Test
    void noAiGradingStartsWhileASolutionIsReadUnlessTheReadIsStale() {
        Examination exam = examination("grading");
        exams.setSolutionFile(exam.getId(), orgId() + "/" + exam.getId() + "-solution.pdf", OffsetDateTime.now());
        OffsetDateTime now = OffsetDateTime.now();
        assertThat(exams.startSolutionParsing(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.SOLUTION_READ_STALE_AFTER), now)).isEqualTo(1);

        assertThat(exams.acquireAiGrading(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.AI_GRADING_STALE_AFTER), now.minus(Examination.SOLUTION_READ_STALE_AFTER))).isZero();

        OffsetDateTime later = now.plusHours(1);
        assertThat(exams.acquireAiGrading(exam.getId(), java.util.UUID.randomUUID(), later,
            later.minus(Examination.AI_GRADING_STALE_AFTER), later.minus(Examination.SOLUTION_READ_STALE_AFTER)))
            .isEqualTo(1);
    }

    @Test
    void aReadAfterAReParseTakesOverTheRunningRead() {
        Examination exam = examination("draft");
        TaskBlock task = new TaskBlock();
        task.setExamId(exam.getId());
        task.setPosition(0);
        task.setType("text");
        task = tasks.save(task);
        exams.setSolutionFile(exam.getId(), orgId() + "/" + exam.getId() + "-solution.pdf", OffsetDateTime.now());
        OffsetDateTime start = OffsetDateTime.now().minusMinutes(1);
        java.util.UUID oldRun = java.util.UUID.randomUUID();
        assertThat(exams.startSolutionParsing(exam.getId(), oldRun, start,
            start.minus(Examination.SOLUTION_READ_STALE_AFTER), start)).isEqualTo(1);

        // The read after the parse passes its own start time as the cutoff.
        OffsetDateTime now = OffsetDateTime.now();
        java.util.UUID newRun = java.util.UUID.randomUUID();
        assertThat(exams.startSolutionParsing(exam.getId(), newRun, now, now, now)).isEqualTo(1);

        assertThat(tasks.updateReferenceAnswer(task.getId(), exam.getId(), oldRun, "for the replaced tasks")).isZero();
        assertThat(exams.finishSolutionParsing(exam.getId(), oldRun, "done", null)).isZero();
        assertThat(tasks.updateReferenceAnswer(task.getId(), exam.getId(), newRun, "current")).isEqualTo(1);
    }

    @Test
    void aReSolveDropsTheAiGradingRunSoTheNextGradingCanStart() {
        Examination exam = examination("grading");
        OffsetDateTime now = OffsetDateTime.now();
        java.util.UUID old = java.util.UUID.randomUUID();
        assertThat(exams.acquireAiGrading(exam.getId(), old, now, now.minus(Examination.AI_GRADING_STALE_AFTER), now))
            .isEqualTo(1);

        exams.clearAiGrading(exam.getId());

        assertThat(exams.aiGradingStillCurrent(exam.getId(), old)).isFalse();
        assertThat(exams.acquireAiGrading(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.AI_GRADING_STALE_AFTER), now)).isEqualTo(1);
        assertThat(exams.releaseAiGrading(exam.getId(), old)).isZero();
    }

    @Test
    void anotherUserCannotUploadOrReadOrGrade() throws Exception {
        Examination exam = examination("grading");

        mvc.perform(multipart(API + exam.getId() + "/solution").file(pdf()).with(as("mallory")))
            .andExpect(status().isNotFound());
        mvc.perform(post(API + exam.getId() + "/solution/parse").with(as("mallory")))
            .andExpect(status().isNotFound());
        mvc.perform(post(API + exam.getId() + "/ai-grade").with(as("mallory")))
            .andExpect(status().isNotFound());
        assertThat(exams.findById(exam.getId()).orElseThrow().getSolutionFileUrl()).isNull();
    }

    @Test
    void readingNeedsAnUploadedSolutionAndTasksButNoParse() throws Exception {
        Examination exam = examination("draft");
        mvc.perform(post(API + exam.getId() + "/solution/parse").with(as("alice")))
            .andExpect(status().isConflict());

        mvc.perform(multipart(API + exam.getId() + "/solution").file(pdf()).with(as("alice")))
            .andExpect(status().isOk());
        // No tasks yet: nothing to attach the solution to.
        mvc.perform(post(API + exam.getId() + "/solution/parse").with(as("alice")))
            .andExpect(status().isConflict());

        // An exam created by hand is never parsed; with tasks its solution can be read.
        TaskBlock task = new TaskBlock();
        task.setExamId(exam.getId());
        task.setPosition(0);
        task.setType("text");
        tasks.save(task);
        mvc.perform(post(API + exam.getId() + "/solution/parse").with(as("alice")))
            .andExpect(status().isAccepted());

        // While the exam itself is being parsed, the read waits for the parse.
        Examination parsing = examination("parsing");
        mvc.perform(multipart(API + parsing.getId() + "/solution").file(pdf()).with(as("alice")))
            .andExpect(status().isOk());
        mvc.perform(post(API + parsing.getId() + "/solution/parse").with(as("alice")))
            .andExpect(status().isConflict());
    }

    @Test
    void aReadThatNeverFinishedIsReportedAsFailedAndMayBeStartedAgain() throws Exception {
        Examination exam = examination("grading");
        exams.setSolutionFile(exam.getId(), orgId() + "/" + exam.getId() + "-solution.pdf", OffsetDateTime.now());
        OffsetDateTime now = OffsetDateTime.now();
        // A read from two hours ago that never finished (the server restarted mid-read).
        assertThat(exams.startSolutionParsing(exam.getId(), java.util.UUID.randomUUID(), now.minusHours(2),
            now.minusHours(2).minus(Examination.SOLUTION_READ_STALE_AFTER), now)).isEqualTo(1);

        mvc.perform(get(API + exam.getId()).with(as("alice")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.solution_status").value("failed"))
            .andExpect(jsonPath("$.solution_error").value(Examination.SOLUTION_READ_INTERRUPTED));

        java.util.UUID fresh = java.util.UUID.randomUUID();
        assertThat(exams.startSolutionParsing(exam.getId(), fresh, now, now.minus(Examination.SOLUTION_READ_STALE_AFTER), now))
            .isEqualTo(1);
        // A running read that is not stale is not taken over.
        assertThat(exams.startSolutionParsing(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.SOLUTION_READ_STALE_AFTER), now)).isZero();
    }

    @Test
    void aReadOvertakenByANewUploadWritesNothing() {
        Examination exam = examination("grading");
        TaskBlock task = new TaskBlock();
        task.setExamId(exam.getId());
        task.setPosition(0);
        task.setType("text");
        task = tasks.save(task);
        String path = orgId() + "/" + exam.getId() + "-solution.pdf";
        OffsetDateTime now = OffsetDateTime.now();
        exams.setSolutionFile(exam.getId(), path, now);
        java.util.UUID oldRun = java.util.UUID.randomUUID();
        assertThat(exams.startSolutionParsing(exam.getId(), oldRun, now, now.minusMinutes(30), now)).isEqualTo(1);

        exams.setSolutionFile(exam.getId(), path, now);

        assertThat(tasks.updateReferenceAnswer(task.getId(), exam.getId(), oldRun, "from the old file")).isZero();
        assertThat(exams.finishSolutionParsing(exam.getId(), oldRun, "done", null)).isZero();
        assertThat(tasks.findById(task.getId()).orElseThrow().getReferenceAnswer()).isNull();
        assertThat(exams.findById(exam.getId()).orElseThrow().getSolutionStatus()).isNull();
    }

    @Test
    void oneAiGradingRunAtATimeAndAStaleOneIsTakenOver() throws Exception {
        Examination exam = examination("grading");
        OffsetDateTime now = OffsetDateTime.now();
        java.util.UUID first = java.util.UUID.randomUUID();
        assertThat(exams.acquireAiGrading(exam.getId(), first, now, now.minus(Examination.AI_GRADING_STALE_AFTER), now))
            .isEqualTo(1);
        mvc.perform(get(API + exam.getId()).with(as("alice")))
            .andExpect(jsonPath("$.ai_grading").value(true));

        assertThat(exams.acquireAiGrading(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.AI_GRADING_STALE_AFTER), now)).isZero();
        assertThat(exams.aiGradingStillCurrent(exam.getId(), first)).isTrue();

        // Two hours later the first run counts as never finished and is taken over.
        OffsetDateTime later = now.plusHours(2);
        java.util.UUID second = java.util.UUID.randomUUID();
        assertThat(exams.acquireAiGrading(exam.getId(), second, later, later.minus(Examination.AI_GRADING_STALE_AFTER), later))
            .isEqualTo(1);
        assertThat(exams.aiGradingStillCurrent(exam.getId(), first)).isFalse();
        assertThat(exams.releaseAiGrading(exam.getId(), first)).isZero();
        assertThat(exams.releaseAiGrading(exam.getId(), second)).isEqualTo(1);
    }

    @Test
    void aiGradingNeedsTheGradingStatus() throws Exception {
        Examination exam = examination("draft");

        mvc.perform(post(API + exam.getId() + "/ai-grade").with(as("alice")))
            .andExpect(status().isConflict());

        exam.setStatus("grading");
        exam.setParsedAt(OffsetDateTime.now());
        exams.save(exam);
        // Nothing has a reference answer: accepted, nothing to grade.
        mvc.perform(post(API + exam.getId() + "/ai-grade").with(as("alice"))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.tasks").value(0))
            .andExpect(jsonPath("$.judge_model").value("qwen4-35b-a3b"));
    }

    @Test
    void anAiGradeIsStoredWithRationaleAndJudgeAndListed() throws Exception {
        Examination exam = examination("grading");
        TaskBlock task = new TaskBlock();
        task.setExamId(exam.getId());
        task.setPosition(0);
        task.setType("text");
        task.setPoints(BigDecimal.valueOf(4));
        task.setReferenceAnswer("A three-digit code.");
        task = tasks.save(task);
        AIAnswer answer = new AIAnswer();
        answer.setTaskId(task.getId());
        answer.setExamId(exam.getId());
        answer.setProvider("logos");
        answer.setModel("openai/gpt-oss-120b");
        answer = answers.save(answer);

        OffsetDateTime now = OffsetDateTime.now();
        java.util.UUID run = java.util.UUID.randomUUID();
        assertThat(exams.acquireAiGrading(exam.getId(), run, now, now.minus(Examination.AI_GRADING_STALE_AFTER), now))
            .isEqualTo(1);
        assertThat(gradeService.recordAiGrade(task.getId(), answer.getId(), run, new BigDecimal("2.50"),
            "Half right.", "gpt-oss-120b")).isTrue();

        mvc.perform(get(API + exam.getId() + "/grades").with(as("alice")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].auto_graded").value(true))
            .andExpect(jsonPath("$[0].rationale").value("Half right."))
            .andExpect(jsonPath("$[0].grader_model").value("gpt-oss-120b"));

        // A teacher's override becomes a manual grade, which the judge then leaves alone.
        Grade grade = grades.findByAnswerId(answer.getId()).orElseThrow();
        grade.setAutoGraded(false);
        grades.save(grade);
        assertThat(gradeService.recordAiGrade(task.getId(), answer.getId(), run, BigDecimal.ZERO, "No.", "gpt-oss-120b"))
            .isFalse();
    }

    @Test
    void renewedLeasesKeepLongRunsFromBeingTakenOver() {
        Examination exam = examination("grading");
        exams.setSolutionFile(exam.getId(), orgId() + "/" + exam.getId() + "-solution.pdf", OffsetDateTime.now());
        OffsetDateTime start = OffsetDateTime.now().minusMinutes(50);
        java.util.UUID read = java.util.UUID.randomUUID();
        assertThat(exams.startSolutionParsing(exam.getId(), read, start,
            start.minus(Examination.SOLUTION_READ_STALE_AFTER), start)).isEqualTo(1);
        OffsetDateTime now = OffsetDateTime.now();

        // Fifty minutes in, the read renewed its lease before its last model call: still running.
        assertThat(exams.renewSolutionParsing(exam.getId(), read, now.minusMinutes(5))).isEqualTo(1);
        assertThat(exams.startSolutionParsing(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.SOLUTION_READ_STALE_AFTER), now)).isZero();
        assertThat(exams.acquireAiGrading(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.AI_GRADING_STALE_AFTER), now.minus(Examination.SOLUTION_READ_STALE_AFTER))).isZero();
        // Another run's renewal changes nothing.
        assertThat(exams.renewSolutionParsing(exam.getId(), java.util.UUID.randomUUID(), now)).isZero();
        assertThat(exams.finishSolutionParsing(exam.getId(), read, "done", null)).isEqualTo(1);

        java.util.UUID grading = java.util.UUID.randomUUID();
        OffsetDateTime gradingStart = now.minusMinutes(90);
        assertThat(exams.acquireAiGrading(exam.getId(), grading, gradingStart,
            gradingStart.minus(Examination.AI_GRADING_STALE_AFTER), now)).isEqualTo(1);
        assertThat(exams.renewAiGrading(exam.getId(), grading, now.minusMinutes(1))).isEqualTo(1);
        assertThat(exams.acquireAiGrading(exam.getId(), java.util.UUID.randomUUID(), now,
            now.minus(Examination.AI_GRADING_STALE_AFTER), now)).isZero();
        assertThat(exams.renewAiGrading(exam.getId(), java.util.UUID.randomUUID(), now)).isZero();
        // Once the exam leaves grading the run's renewal fails, which stops it.
        exams.updateStatus(exam.getId(), "finished");
        assertThat(exams.renewAiGrading(exam.getId(), grading, now)).isZero();
    }

    @Test
    void aSupersededGradingRunWritesNoGrade() {
        Examination exam = examination("grading");
        TaskBlock task = new TaskBlock();
        task.setExamId(exam.getId());
        task.setPosition(0);
        task.setType("text");
        task.setPoints(BigDecimal.valueOf(4));
        task = tasks.save(task);
        AIAnswer answer = new AIAnswer();
        answer.setTaskId(task.getId());
        answer.setExamId(exam.getId());
        answer.setProvider("logos");
        answer.setModel("m");
        answer = answers.save(answer);
        OffsetDateTime start = OffsetDateTime.now().minusHours(2);
        java.util.UUID stale = java.util.UUID.randomUUID();
        assertThat(exams.acquireAiGrading(exam.getId(), stale, start, start.minus(Examination.AI_GRADING_STALE_AFTER),
            start)).isEqualTo(1);
        // The stale run is taken over while one of its judge calls is still under way.
        OffsetDateTime now = OffsetDateTime.now();
        java.util.UUID current = java.util.UUID.randomUUID();
        assertThat(exams.acquireAiGrading(exam.getId(), current, now, now.minus(Examination.AI_GRADING_STALE_AFTER), now))
            .isEqualTo(1);

        assertThat(gradeService.recordAiGrade(task.getId(), answer.getId(), current, new BigDecimal("3"),
            "New reference.", "qwen4-35b-a3b")).isTrue();
        assertThat(gradeService.recordAiGrade(task.getId(), answer.getId(), stale, new BigDecimal("1"),
            "Old reference.", "qwen4-35b-a3b")).isFalse();
        assertThat(grades.findByAnswerId(answer.getId()).orElseThrow().getScore()).isEqualByComparingTo("3");
    }
}
