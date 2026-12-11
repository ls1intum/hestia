package de.tum.cit.hestia.assessment.grading;

import de.tum.cit.hestia.assessment.shared.Access;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Grades", description = "Scores for AI answers — one grade per current answer, auto or manual.")
public class AiGradingController {

    /** {@code judge_model}: an id of the solver catalog; omitted means the default (TUM's qwen4-35b-a3b). */
    public record AiGradeRequest(String judge_model) {}

    private final AiGradingService service;

    public AiGradingController(AiGradingService service) {
        this.service = service;
    }

    @Operation(
        summary = "Grade the AI's answers of an exam",
        description = """
            Grades the AI model's own answers against the model solution, to show how solvable the \
            exam is for a model; it never grades students. \
            Lets an AI judge grade every task that has a current AI answer, a reference answer and \
            points, against the reference answer, and returns **202** with \
            `{ ok, judge_model, tasks }` right away (`tasks` 0 = nothing to grade). Each grade is \
            written with `auto_graded = true`, a `rationale` and the `grader_model`; a grade a \
            person set is never overwritten. A choice task with marked correct options is left to the \
            exact grading. Grades arrive as `progress` events on `GET /api/exams/{id}/events`; while a \
            run is going on the exam reports `ai_grading: true`.

            The body is optional; `judge_model` is a solver-catalog id (default `qwen4-35b-a3b`). \
            An external judge needs the user's consent.""")
    @ApiResponse(responseCode = "202", description = "Grading started, or nothing to grade.")
    @ApiResponse(responseCode = "403", description = "The caller may only read the exam's course.")
    @ApiResponse(responseCode = "404", description = "No such exam, or `examId` is not a valid UUID.")
    @ApiResponse(responseCode = "409", description = "The exam is not in `grading`, an AI grading run is already going on, or the model solution is still being read.")
    @ApiResponse(responseCode = "410", description = "The judge model has been retired.")
    @ApiResponse(responseCode = "428", description = "The judge is an external model and the user has not consented (`code: CONSENT_REQUIRED`).")
    @ApiResponse(responseCode = "429", description = "Daily limit reached (`code: JOB_LIMIT_EXCEEDED`).")
    @ApiResponse(responseCode = "503", description = "The grading pool is full; nothing was graded, but the job counts against the daily limit.")
    @PostMapping("/exams/{examId}/ai-grade")
    public ResponseEntity<Map<String, Object>> grade(@PathVariable String examId,
                                                     @RequestBody(required = false) AiGradeRequest req) {
        AiGradingService.Plan plan = service.start(Access.id(examId), req == null ? null : req.judge_model());
        return ResponseEntity.accepted().body(Map.of(
            "ok", true, "judge_model", plan.judgeModel(), "tasks", plan.tasks()));
    }
}
