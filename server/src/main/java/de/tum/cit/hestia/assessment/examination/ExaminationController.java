package de.tum.cit.hestia.assessment.examination;
import de.tum.cit.hestia.assessment.shared.Patch;
import de.tum.cit.hestia.assessment.shared.Access;

import de.tum.cit.hestia.assessment.error.ApiException;
import de.tum.cit.hestia.core.CourseApi;
import de.tum.cit.hestia.core.CourseRole;
import de.tum.cit.hestia.core.CurrentUser;
import de.tum.cit.hestia.core.OrgContext;
import de.tum.cit.hestia.assessment.storage.StorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/exams")
@Tag(name = "Exams", description = """
    Exam lifecycle. Status moves `parsing → draft → ready → evaluating → grading → finished`, \
    or `failed`. Every exam belongs to a course; every endpoint is scoped to the exams of the courses the caller is a member of.""")
public class ExaminationController {

    public record CreateExaminationRequest(
        String title,
        String source, String status, String source_file_url,
        String parser_model, String solver_model, String course_id
    ) {}

    public record MoveExaminationRequest(String courseId) {}

    /** Optional overrides for a duplicate; null/blank fields fall back to the copy defaults. */
    public record DuplicateExaminationRequest(String title, String solver_model) {}

    private final ExaminationRepository examRepository;
    private final Access access;
    private final ExaminationService examService;
    private final StorageService storage;
    private final ExaminationProgressService progress;
    private final CurrentUser currentUser;
    private final CourseApi courses;

    public ExaminationController(ExaminationRepository examRepository, Access access, ExaminationService examService,
                          StorageService storage, ExaminationProgressService progress,
                          CurrentUser currentUser, CourseApi courses) {
        this.currentUser = currentUser;
        this.courses = courses;
        this.examRepository = examRepository;
        this.access = access;
        this.examService = examService;
        this.storage = storage;
        this.progress = progress;
    }

    @Operation(
        summary = "List the caller's exams",
        description = "Newest first, each with its task and graded-task counts for the dashboard's progress column.")
    @GetMapping
    public List<ExaminationDtos.ExaminationListItemDto> list() {
        List<UUID> courseIds = courses.idsMine(CourseRole.VIEWER);
        List<Examination> exams = courseIds.isEmpty()
            ? List.of() : examRepository.findByCourseIdInOrderByCreatedAtDesc(courseIds);
        var counts = progress.countsFor(exams.stream().map(Examination::getId).toList());
        return exams.stream()
            .map(e -> ExaminationDtos.ExaminationListItemDto.from(e,
                counts.getOrDefault(e.getId(), ExaminationProgressService.Counts.EMPTY)))
            .toList();
    }

    @Operation(summary = "Get one exam")
    @ApiResponse(responseCode = "403", description = "The caller may only read the exam's course.")
    @ApiResponse(responseCode = "404", description = "No such exam, or `id` is not a valid UUID.")
    @GetMapping("/{id}")
    public ExaminationDtos.ExaminationDto get(@PathVariable String id) {
        return ExaminationDtos.ExaminationDto.from(access.requireExamination(Access.id(id)));
    }

    @Operation(
        summary = "Create an exam",
        description = """
            **`source` is required** and must be `pdf` or `manual` — omitting it fails the \
            not-null constraint and surfaces as a 409. Everything else falls back to a column \
            default (`title` empty, `status` `draft`). `created_by` is stamped from the caller and \
            cannot be set.

            `course_id` (a core course id) puts the exam into that course; without it the exam goes \
            into the caller's personal course. The caller needs editor rights in the course.""")
    @ApiResponse(responseCode = "403", description = "The caller may only read the course.")
    @ApiResponse(responseCode = "404", description = "The course does not exist or the caller is not a member.")
    @ApiResponse(responseCode = "409", description = "A required field was omitted — most often `source`.")
    @PostMapping
    public ExaminationDtos.ExaminationDto create(@RequestBody CreateExaminationRequest req) {
        Examination e = new Examination();
        e.setCreatedBy(currentUser.userId());
        if (req.course_id() == null || req.course_id().isBlank()) {
            e.setCourseId(courses.personalCourse().id());
        } else {
            UUID courseId = Access.courseId(req.course_id());
            access.requireCourseWrite(courseId);
            e.setCourseId(courseId);
        }
        if (req.title() != null) e.setTitle(req.title());
        if (req.source() != null) e.setSource(req.source());
        if (req.status() != null) e.setStatus(req.status());
        if (req.source_file_url() != null) e.setSourceFileUrl(req.source_file_url());
        if (req.parser_model() != null) e.setParserModel(req.parser_model());
        if (req.solver_model() != null) e.setSolverModel(req.solver_model());
        return ExaminationDtos.ExaminationDto.from(examRepository.save(e));
    }

    @Operation(
        summary = "Move an exam to another course",
        description = """
            Puts the exam into the course `courseId`. The links of the exam's tasks to learning \
            goals of the old course are removed; links to goals of other courses stay. Needs \
            editor rights in both courses.""")
    @ApiResponse(responseCode = "400", description = "`courseId` is missing.")
    @ApiResponse(responseCode = "403", description = "The caller may only read one of the courses.")
    @ApiResponse(responseCode = "404", description = "No such exam or course, or the caller is not a member.")
    @PutMapping("/{id}/course")
    public ExaminationDtos.ExaminationDto moveToCourse(@PathVariable String id,
                                                       @RequestBody MoveExaminationRequest req) {
        if (req == null || req.courseId() == null || req.courseId().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "courseId is required");
        }
        Examination e = access.requireExaminationForWrite(Access.id(id));
        UUID target = Access.courseId(req.courseId());
        access.requireCourseWrite(target);
        return ExaminationDtos.ExaminationDto.from(examService.moveToCourse(e, target));
    }

    /** Statuses the client may set directly (mirrors the DB check constraint). */
    private static final Set<String> PATCHABLE_STATUSES =
        Set.of("draft", "parsing", "failed", "ready", "evaluating", "grading", "finished");

    @Operation(
        summary = "Update an exam",
        description = """
            Sparse update — only the keys present in the body are written. Accepts `title`, \
            `status`, `parse_error`, `parser_model`, `solver_model` and \
            `source_file_url`. The course changes through `PUT /api/exams/{id}/course`.

            `parse_phase` is internal progress state and deliberately not patchable. `status` \
            must be one of `draft`, `parsing`, `failed`, `ready`, `evaluating`, `grading`, \
            `finished`; setting it to `finished` additionally requires every task to be graded.""")
    @ApiResponse(responseCode = "400", description = "Unknown `status` value.")
    @ApiResponse(responseCode = "403", description = "The caller may only read the exam's course.")
    @ApiResponse(responseCode = "404", description = "No such exam, or `id` is not a valid UUID.")
    @ApiResponse(responseCode = "409", description = "Tried to finish an exam that still has ungraded tasks.")
    @PatchMapping("/{id}")
    public ExaminationDtos.ExaminationDto patch(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Examination e = access.requireExaminationForWrite(Access.id(id));
        if (Patch.has(body, "title")) e.setTitle(Patch.str(body.get("title")));
        // status/parse_error stay client-writable — the frontend's retry-parse,
        // cancel-recovery, and finish-grading flows patch them — but the status
        // value is validated so a bad one is a 400, not an opaque constraint 500.
        // parse_phase is internal progress state and deliberately NOT patchable.
        if (Patch.has(body, "status")) {
            String status = Patch.str(body.get("status"));
            if (status == null || !PATCHABLE_STATUSES.contains(status)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid status: " + status);
            }
            // An exam may only be finished when every task is graded — keeps the
            // finished ⟺ all-graded invariant that the live-derived results rely on.
            if ("finished".equals(status)) {
                ExaminationProgressService.Counts c = progress.countsFor(List.of(e.getId()))
                    .getOrDefault(e.getId(), ExaminationProgressService.Counts.EMPTY);
                if (c.taskCount() == 0 || c.gradedCount() < c.taskCount()) {
                    throw new ApiException(HttpStatus.CONFLICT,
                        "All tasks must be graded before the exam can be finished.");
                }
            }
            e.setStatus(status);
        }
        if (Patch.has(body, "parse_error")) e.setParseError(Patch.str(body.get("parse_error")));
        if (Patch.has(body, "parser_model")) e.setParserModel(Patch.str(body.get("parser_model")));
        if (Patch.has(body, "solver_model")) e.setSolverModel(Patch.str(body.get("solver_model")));
        if (Patch.has(body, "source_file_url")) e.setSourceFileUrl(Patch.str(body.get("source_file_url")));
        return ExaminationDtos.ExaminationDto.from(examRepository.save(e));
    }

    @Operation(
        summary = "Delete an exam",
        description = """
            Deletes the exam and cascades to its sections, tasks, blocks, figures, answers, and \
            grades. The source PDF, the model solution and figure objects are removed from storage on a best-effort \
            basis — a storage failure does not block the delete. Parse metrics survive by design.""")
    @ApiResponse(responseCode = "204", description = "Deleted.")
    @ApiResponse(responseCode = "403", description = "The caller may only read the exam's course.")
    @ApiResponse(responseCode = "404", description = "No such exam, or `id` is not a valid UUID.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        Examination e = access.requireExaminationForWrite(Access.id(id));
        // Best-effort storage cleanup: the source PDF and every figure object
        // under this exam's prefix. DB children (sections/tasks/blocks/figures,
        // answers/grades) cascade via FKs.
        if (e.getSourceFileUrl() != null && !e.getSourceFileUrl().isBlank()) {
            try { storage.delete("exam-pdfs", e.getSourceFileUrl()); } catch (RuntimeException ignored) {}
        }
        if (e.getSolutionFileUrl() != null) {
            try { storage.delete("exam-pdfs", e.getSolutionFileUrl()); } catch (RuntimeException ignored) {}
        }
        try { storage.deletePrefix("exam-figures", OrgContext.require() + "/" + e.getId()); } catch (RuntimeException ignored) {}
        examService.deleteExamination(e);
        return ResponseEntity.noContent().build();
    }

    /**
     * Cancel an in-progress parse/evaluate; 409 if the exam is not processing.
     * The background job is fire-and-forget and cannot be interrupted — the
     * status revert below is what stops it from finalizing. See
     * {@link ExaminationRepository#cancelParsing} / {@link ExaminationRepository#cancelEvaluating}
     * for why the two paths land in different statuses.
     */
    @Operation(
        summary = "Cancel an in-progress parse or evaluation",
        description = """
            Reverts the exam's status, which is what actually stops the run — the background \
            job is fire-and-forget and cannot be interrupted, so it finishes its current step \
            and then declines to finalize.

            The two paths land differently on purpose: cancelling a parse leaves the exam \
            `failed` (there is no usable structure yet), while cancelling an evaluation returns \
            it to `ready` so the intact, edited exam goes back to the editor rather than into an \
            error state.""")
    @ApiResponse(responseCode = "403", description = "The caller may only read the exam's course.")
    @ApiResponse(responseCode = "404", description = "No such exam, or `id` is not a valid UUID.")
    @ApiResponse(responseCode = "409", description = "The exam is not currently parsing or evaluating.")
    @PostMapping("/{id}/cancel")
    public ExaminationDtos.ExaminationDto cancel(@PathVariable String id) {
        Examination e = access.requireExaminationForWrite(Access.id(id));
        int updated = "evaluating".equals(e.getStatus())
            ? examRepository.cancelEvaluating(e.getId())
            : examRepository.cancelParsing(e.getId(), "Parsing cancelled.");
        if (updated == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "Exam is not currently processing");
        }
        return ExaminationDtos.ExaminationDto.from(examRepository.findById(e.getId()).orElse(e));
    }

    @Operation(
        summary = "Duplicate an exam",
        description = """
            Copies the exam's content — sections, tasks, blocks, figures, and the source PDF — \
            into a fresh `draft` owned by the caller. Answers and grades are **not** copied, and \
            neither are learning-goal links: the copy gets its goals when its \
            sections are confirmed.

            The body is optional; `title` and `solver_model` override the copy defaults when \
            given, otherwise the title gets a `(Copy)` suffix.""")
    @ApiResponse(responseCode = "403", description = "The caller may only read the exam's course.")
    @ApiResponse(responseCode = "404", description = "No such exam, or `id` is not a valid UUID.")
    @PostMapping("/{id}/duplicate")
    public ExaminationDtos.ExaminationDto duplicate(@PathVariable String id,
                                      @RequestBody(required = false) DuplicateExaminationRequest req) {
        Examination src = access.requireExaminationForWrite(Access.id(id));
        return ExaminationDtos.ExaminationDto.from(examService.duplicateExamination(
            src, currentUser.userId(),
            req == null ? null : req.title(),
            req == null ? null : req.solver_model()));
    }
}
