package de.tum.cit.hestia.assessment.solution;

import de.tum.cit.hestia.assessment.shared.Access;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Model solution", description = "Read an exam's model solution into the reference answers of its tasks.")
public class SolutionController {

    private final SolutionParseService service;

    public SolutionController(SolutionParseService service) {
        this.service = service;
    }

    @Operation(
        summary = "Read an exam's model solution",
        description = """
            Starts reading the uploaded model solution (`POST /api/exams/{examId}/solution`) and \
            returns **202** right away. The exam's parser model gets the solution and the exam's \
            tasks and fills in each covered task's `reference_answer`; tasks the solution does not \
            cover keep theirs. Progress is the exam's `solution_status` (`parsing`, then `done` or \
            `failed` with `solution_error`; `done` with `solution_error` when some tasks got no \
            answer), announced over `GET /api/exams/{id}/events`. If the exam is in `grading` when \
            the read is done, AI grading starts in this read's job, with the judge of the latest AI grade \
            (the default judge if there is none, or if that judge is external or retired).""")
    @ApiResponse(responseCode = "202", description = "Reading started.")
    @ApiResponse(responseCode = "403", description = "The caller may only read the exam's course.")
    @ApiResponse(responseCode = "404", description = "No such exam, or `examId` is not a valid UUID.")
    @ApiResponse(responseCode = "409",
        description = "No solution uploaded, the exam has no tasks or is still being parsed, the solution is already being read, or AI grading is running.")
    @ApiResponse(responseCode = "428", description = "The exam's parser is an external model and the user has not consented (`code: CONSENT_REQUIRED`).")
    @ApiResponse(responseCode = "429", description = "Daily limit reached (`code: JOB_LIMIT_EXCEEDED`).")
    @ApiResponse(responseCode = "503",
        description = "The server is too busy; nothing was read, but the job counts against the daily limit.")
    @PostMapping("/exams/{examId}/solution/parse")
    public ResponseEntity<Map<String, Object>> parse(@PathVariable String examId) {
        service.start(Access.id(examId));
        return ResponseEntity.accepted().body(Map.of("ok", true, "exam_id", examId, "solution_status", "parsing"));
    }
}
