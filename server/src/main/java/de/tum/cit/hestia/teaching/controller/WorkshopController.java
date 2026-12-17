package de.tum.cit.hestia.teaching.controller;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import de.tum.cit.hestia.teaching.dto.*;
import de.tum.cit.hestia.teaching.facade.WorkshopSessionFacade;
import de.tum.cit.hestia.teaching.service.PdfExportService;
import de.tum.cit.hestia.teaching.service.WorkshopService;
import de.tum.cit.hestia.teaching.util.FileNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import de.tum.cit.hestia.core.UploadConfirmation;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sessions, generation and exports. Errors are turned into HTTP answers by {@link ApiExceptionHandler};
 * every endpoint that takes a session or course id checks the course role first.
 */
@RestController
@RequestMapping("/api/workshop")
public class WorkshopController {

    private static final Logger log = LoggerFactory.getLogger(WorkshopController.class);
    private static final MediaType PPTX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.presentationml.presentation");
    private static final String DEFAULT_TEMPLATE = "templates/workshopper-default.pptx";

    private final WorkshopService service;
    private final PdfExportService pdfService;
    private final WorkshopSessionFacade facade;
    private final UploadConfirmation uploadConfirmation;
    private final ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();
    /** The platform's document upload limit ({@code hestia.uploads.max-file-size}), 413 above it. */
    private final long maxTemplateBytes;

    public WorkshopController(WorkshopService service, PdfExportService pdfService, WorkshopSessionFacade facade,
            UploadConfirmation uploadConfirmation,
            @org.springframework.beans.factory.annotation.Value("${hestia.uploads.max-file-size:50MB}")
            org.springframework.util.unit.DataSize maxTemplateSize) {
        this.maxTemplateBytes = maxTemplateSize.toBytes();
        this.service = service;
        this.uploadConfirmation = uploadConfirmation;
        this.pdfService = pdfService;
        this.facade = facade;
    }

    // ── Generation ──────────────────────────────────────────────────────────

    /** Generates the timetable (or a single block of it) from the goals and the client-built skeleton. */
    @PostMapping("/session")
    public WorkshopSessionDto generateSession(@RequestBody GenerateSessionRequestDto request) throws Exception {
        return facade.generateAndSaveSession(request);
    }

    /** Generates the slides of one block (preview in the slide workstation). */
    @PostMapping("/export/block-slides")
    public List<Map<String, Object>> exportBlockSlides(@RequestBody BlockSlidesRequestDto request) throws Exception {
        return facade.generateBlockSlides(request.block(), request.meta(), request.goals());
    }

    /** Checks one learning goal; returns suggestions to split or refine it (empty if it looks fine). */
    @PostMapping("/refine-goal")
    public List<GoalSuggestionDto> refineGoal(@RequestBody RefineGoalRequestDto request) throws Exception {
        return facade.refineGoal(request);
    }

    /** Fixes grammar and typos in the goals without changing their meaning. */
    @PostMapping("/fix-goals-grammar")
    public List<String> fixGoalsGrammar(@RequestBody List<String> goals) {
        try {
            return facade.fixGoalsGrammar(goals);
        } catch (Exception e) {
            // Optional polish: if the LLM call fails, the wizard continues with the goals as entered
            log.warn("Grammar fix failed, returning the original goals: {}", e.getMessage());
            return goals;
        }
    }

    // ── Exports ─────────────────────────────────────────────────────────────

    /** Renders the session timetable as a PDF (no LLM call). */
    @PostMapping(value = "/export/pdf", produces = "application/pdf")
    public ResponseEntity<Resource> exportPdf(@RequestBody PdfExportRequestDto request) throws Exception {
        return file(pdfService.exportToPdf(request), FileNames.timetable(titleOf(request.session())), MediaType.APPLICATION_PDF);
    }

    /** Generates the slide deck with the LLM, in the session's effective template. */
    @PostMapping(value = "/export/pptx", produces = "application/vnd.openxmlformats-officedocument.presentationml.presentation")
    public ResponseEntity<Resource> exportPptx(@RequestBody PdfExportRequestDto request) throws Exception {
        return file(buildDeck(request.session(), request.meta(), null, null), FileNames.slides(titleOf(request.session())), PPTX);
    }

    /** Builds the slide deck from slides that were already generated (no LLM call). */
    @PostMapping(value = "/export/pptx-assemble", produces = "application/vnd.openxmlformats-officedocument.presentationml.presentation")
    public ResponseEntity<Resource> exportPptxAssemble(@RequestBody PptxAssembleRequestDto request) throws Exception {
        return file(buildDeck(request.session(), request.meta(), request.prebuiltSlides(), null), FileNames.slides(titleOf(request.session())), PPTX);
    }

    /**
     * Builds the slide deck from the given slides, in an uploaded template if one is sent,
     * otherwise in the template stored for the session (or its course).
     */
    @PostMapping(value = "/export/pptx-with-template", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Resource> exportPptxWithTemplate(
            @RequestParam("session") String sessionJson,
            @RequestParam("meta") String metaJson,
            @RequestParam(value = "slides", required = false) String slidesJson,
            @RequestPart(value = "template", required = false) MultipartFile template) throws Exception {
        if (template != null && !template.isEmpty()) {
            uploadConfirmation.requireConfirmed();
        }
        WorkshopSessionDto session = mapper.readValue(sessionJson, WorkshopSessionDto.class);
        WorkshopInputDto meta = mapper.readValue(metaJson, WorkshopInputDto.class);
        List<Map<String, Object>> slides = slidesJson == null || slidesJson.isBlank() ? null
                : mapper.readValue(slidesJson, new TypeReference<List<Map<String, Object>>>() {});
        byte[] pptx = buildDeck(session, meta, slides, template != null && !template.isEmpty() ? template : null);
        return file(pptx, FileNames.slides(session.title()), PPTX);
    }

    /** All finished sessions of a course as one ZIP of PDFs and PPTXs. */
    @GetMapping(value = "/export/course/{id}/zip", produces = "application/zip")
    public ResponseEntity<Resource> exportCourseZip(@PathVariable String id) throws Exception {
        facade.verifyCourseRead(id);
        String courseTitle = service.getCourse(id).map(SessionDetailDto::title).orElse(null);
        return file(facade.exportCourseZip(id), FileNames.course(courseTitle), MediaType.parseMediaType("application/zip"));
    }

    // ── Sessions ────────────────────────────────────────────────────────────

    /** Lists the user's sessions (summaries, no blocks). */
    @GetMapping("/sessions")
    public List<SessionSummaryDto> listSessions() {
        return service.listSessions();
    }

    /** The full session including its draft state, for resuming it. */
    @GetMapping("/sessions/{id}")
    public ResponseEntity<SessionDetailDto> getSession(@PathVariable String id) {
        facade.verifyRead(id);
        return ResponseEntity.of(service.getSession(id));
    }

    /** Creates or updates a draft (called while the user moves through the wizard); returns {"id": ...}. */
    @PostMapping("/sessions/draft")
    public Map<String, String> saveDraft(@RequestBody SaveDraftRequestDto request) {
        if (request.sessionId() != null && !request.sessionId().isBlank()) {
            facade.verifyWrite(request.sessionId());
        }
        if (request.courseId() != null && !request.courseId().isBlank()) {
            facade.verifyCourseWrite(request.courseId());
        }
        return Map.of("id", service.saveDraft(request));
    }

    /** Saves the generated slides of a session, keyed by block index. */
    @PostMapping("/sessions/{id}/slides")
    public Map<String, Boolean> saveSlides(@PathVariable String id,
                                           @RequestBody Map<Integer, List<Map<String, Object>>> slidesCache) throws Exception {
        facade.verifyWrite(id);
        service.saveSlides(id, slidesCache);
        return Map.of("success", true);
    }

    /** Marks a session as finished. */
    @PutMapping("/sessions/{id}/finish")
    public Map<String, Boolean> finishSession(@PathVariable String id) {
        facade.verifyWrite(id);
        service.finishSession(id);
        return Map.of("success", true);
    }

    @PutMapping("/sessions/{id}/rename")
    public ResponseEntity<Map<String, Object>> renameSession(@PathVariable String id, @RequestBody Map<String, String> body) {
        facade.verifyWrite(id);
        String newTitle = body.get("title");
        if (newTitle == null || newTitle.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Title is required"));
        }
        service.renameSession(id, newTitle);
        return ResponseEntity.ok(Map.of("success", true));
    }

    /** Saves the dashboard order of the given sessions. */
    @PutMapping("/sessions/reorder")
    public Map<String, Boolean> reorderSessions(@RequestBody List<String> sessionIds) {
        sessionIds.forEach(facade::verifyWrite);
        service.reorderSessions(sessionIds);
        return Map.of("success", true);
    }

    /**
     * Moves a session into another course ({"courseId": "..."}); needs EDITOR in both courses. The
     * session's alignment links to goals of the old course are removed.
     */
    @PutMapping("/sessions/{id}/course")
    public Map<String, Boolean> moveSession(@PathVariable String id, @RequestBody Map<String, String> body) {
        facade.verifyWrite(id);
        String courseId = body.get("courseId");
        if (courseId == null || courseId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "courseId is required");
        }
        facade.verifyCourseWrite(courseId);
        service.moveSession(id, WorkshopService.uuid(courseId));
        return Map.of("success", true);
    }

    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> deleteSession(@PathVariable String id) {
        facade.verifyWrite(id);
        service.deleteSession(id);
        return ResponseEntity.noContent().build();
    }

    // ── Slide templates ─────────────────────────────────────────────────────

    @PostMapping(value = "/sessions/{id}/template", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Boolean> uploadTemplate(@PathVariable String id, @RequestPart("template") MultipartFile template) throws IOException {
        facade.verifyWrite(id);
        uploadConfirmation.requireConfirmed();
        service.saveTemplate(id, readTemplate(template), template.getOriginalFilename());
        return Map.of("success", true);
    }

    /** Removes the template from this session only (its own upload, and inheriting the course template). */
    @DeleteMapping("/sessions/{id}/template")
    public Map<String, Boolean> deleteTemplate(@PathVariable String id) {
        facade.verifyWrite(id);
        service.deleteTemplate(id);
        return Map.of("success", true);
    }

    @PostMapping("/courses/{id}/template")
    public ResponseEntity<Void> uploadCourseTemplate(@PathVariable String id, @RequestPart("template") MultipartFile template) throws IOException {
        facade.verifyCourseWrite(id);
        uploadConfirmation.requireConfirmed();
        service.saveCourseTemplate(id, readTemplate(template), template.getOriginalFilename());
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/courses/{id}/template")
    public ResponseEntity<Void> deleteCourseTemplate(@PathVariable String id) {
        facade.verifyCourseWrite(id);
        service.deleteCourseTemplate(id);
        return ResponseEntity.noContent().build();
    }

    /** Simple health check; the only endpoint that needs no login. */
    @GetMapping("/health")
    public String health() {
        return "OK";
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    /**
     * Builds the PPTX for a session. Uses the uploaded template if given, otherwise the session's
     * effective template (own upload, then course template), otherwise the default design.
     * Slides are generated with the LLM when {@code prebuiltSlides} is null.
     */
    private byte[] buildDeck(WorkshopSessionDto session, WorkshopInputDto meta,
                             List<Map<String, Object>> prebuiltSlides, MultipartFile uploadedTemplate) throws Exception {
        String sessionId = session != null ? session.id() : null;
        if (sessionId != null) {
            facade.verifyRead(sessionId);
        }
        if (uploadedTemplate != null) {
            return facade.assemblePptx(session, meta, prebuiltSlides, uploadedTemplate.getInputStream(), true);
        }
        byte[] stored = sessionId != null ? service.getTemplate(sessionId) : null;
        InputStream template = stored != null ? new ByteArrayInputStream(stored) : defaultTemplate();
        return facade.assemblePptx(session, meta, prebuiltSlides, template, stored != null);
    }

    private static InputStream defaultTemplate() {
        try {
            return new ClassPathResource(DEFAULT_TEMPLATE).getInputStream();
        } catch (IOException e) {
            log.warn("Failed to load default template", e);
            return null;
        }
    }

    /** The uploaded template's bytes, if it opens as a PowerPoint file (400 otherwise, instead of failing at export). */
    private byte[] readTemplate(MultipartFile template) throws IOException {
        if (template.getSize() > maxTemplateBytes) {
            throw new org.springframework.web.multipart.MaxUploadSizeExceededException(maxTemplateBytes);
        }
        byte[] bytes = template.getBytes();
        try (XMLSlideShow ignored = new XMLSlideShow(new ByteArrayInputStream(bytes))) {
            return bytes;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This file is not a PowerPoint (.pptx) file.");
        }
    }

    private static String titleOf(WorkshopSessionDto session) {
        return session != null ? session.title() : null;
    }

    /** A file download; the name is encoded by ContentDisposition, so quotes or non-ASCII in titles are safe. */
    private static ResponseEntity<Resource> file(byte[] bytes, String fileName, MediaType type) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString())
                .contentType(type)
                .contentLength(bytes.length)
                .body(new ByteArrayResource(bytes));
    }
}
