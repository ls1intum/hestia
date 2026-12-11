package de.tum.cit.hestia.assessment.solution;

import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.ConsentRequiredException;
import de.tum.cit.hestia.ai.LlmContent;
import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmJobs;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.assessment.ai.ParserStrategies;
import de.tum.cit.hestia.assessment.ai.ParserStrategy;
import de.tum.cit.hestia.assessment.ai.ProviderKind;
import de.tum.cit.hestia.assessment.ai.StrategyModels;
import de.tum.cit.hestia.assessment.error.ApiException;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.examination.ExaminationRepository;
import de.tum.cit.hestia.assessment.grading.AiGradingService;
import de.tum.cit.hestia.assessment.parse.PdfPageCounter;
import de.tum.cit.hestia.assessment.parse.PdfRasterizer;
import de.tum.cit.hestia.assessment.shared.Access;
import de.tum.cit.hestia.assessment.sse.SseHub;
import de.tum.cit.hestia.assessment.storage.StorageService;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.core.OrgContext;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Reads an exam's model solution into the reference answers of its tasks: the solution document
 * and the exam's parsed task list go to the exam's parser model (TUM's Logos model by default),
 * which answers through the forced tool {@code submit_reference_answers}. Only tasks of this exam
 * are written. Runs on the solver pool; the state is {@code exams.solution_status}.
 */
@Service
public class SolutionParseService {

    private static final Logger log = LoggerFactory.getLogger(SolutionParseService.class);

    static final String MODULE = "assessment";
    static final String PURPOSE = "exam-solution";
    public static final String BUCKET = "exam-pdfs";
    private static final int MAX_PAGES = 100;
    private static final float RASTERIZE_DPI = 150f;

    static final String ERR_OPEN = "The model solution could not be opened. Please upload it again.";
    static final String ERR_PAGES = "The model solution has no readable pages or more than " + MAX_PAGES + ".";
    static final String ERR_NO_TASKS = "The exam has no tasks to attach the model solution to.";
    static final String ERR_NO_MATCH = "The AI found no answers in the model solution that match the exam's tasks.";
    static final String ERR_CONSENT = "Reading stopped because your consent to external AI models is no longer given.";
    static final String ERR_AI = "The AI service could not read the model solution right now. Please try again later.";
    static final String ERR_UNEXPECTED = "An unexpected error occurred while reading the model solution.";
    static final String ERR_BUSY = "The server was too busy to read the model solution. Please read it again.";

    /** Done, but the second pass for skipped tasks failed: {@code n} tasks kept no reference answer. */
    static String partial(int n) {
        return "The model solution was read, but the AI service failed before " + n + " task"
            + (n == 1 ? "" : "s") + " got a reference answer. Read it again to fill them in.";
    }

    private final ExaminationRepository exams;
    private final TaskBlockRepository tasks;
    private final StorageService storage;
    private final LlmGateway gateway;
    private final LlmJobs jobs;
    private final Access access;
    private final PdfRasterizer rasterizer;
    private final PdfPageCounter pageCounter;
    private final SseHub sse;
    private final Executor executor;
    private final AiGradingService aiGrading;

    public SolutionParseService(ExaminationRepository exams, TaskBlockRepository tasks, StorageService storage,
                                LlmGateway gateway, LlmJobs jobs, Access access, PdfRasterizer rasterizer,
                                PdfPageCounter pageCounter, SseHub sse,
                                @Qualifier("solverExecutor") Executor executor, AiGradingService aiGrading) {
        this.aiGrading = aiGrading;
        this.exams = exams;
        this.tasks = tasks;
        this.storage = storage;
        this.gateway = gateway;
        this.jobs = jobs;
        this.access = access;
        this.rasterizer = rasterizer;
        this.pageCounter = pageCounter;
        this.sse = sse;
        this.executor = executor;
    }

    /**
     * Store a newly uploaded solution PDF for an exam the caller may change; it is not read yet.
     * Refused (409) while AI grading runs. Every upload gets its own key and the guarded update
     * switches the exam over to it, so a refused or failed upload leaves the current solution, file
     * and record, untouched; the replaced file is deleted afterwards, best effort.
     */
    public String store(Examination exam, byte[] pdf) {
        OffsetDateTime now = OffsetDateTime.now();
        if (exam.aiGradingRunning(now)) {
            throw aiGradingRunning();
        }
        String previous = exam.getSolutionFileUrl();
        String path = OrgContext.require() + "/" + exam.getId() + "-solution-" + UUID.randomUUID() + ".pdf";
        storage.store(BUCKET, path, pdf);
        boolean switched;
        try {
            switched = exams.setSolutionFile(exam.getId(), path, now.minus(Examination.AI_GRADING_STALE_AFTER)) > 0;
        } catch (RuntimeException e) {
            deleteQuietly(path);
            throw e;
        }
        if (!switched) {
            deleteQuietly(path);
            throw aiGradingRunning();
        }
        if (previous != null && !previous.equals(path)) {
            deleteQuietly(previous);
        }
        sse.examUpdated(exam.getId());
        return path;
    }

    private void deleteQuietly(String path) {
        try {
            storage.delete(BUCKET, path);
        } catch (RuntimeException e) {
            log.warn("solution: could not delete a stored solution file: {}", e.getClass().getSimpleName());
        }
    }

    private static ApiException aiGradingRunning() {
        return new ApiException(HttpStatus.CONFLICT,
            "AI grading is running against the current model solution. Please wait until it is done.");
    }

    /**
     * Start reading the solution on the caller's request: needs write access, an uploaded solution
     * and an exam with tasks that is not being parsed and not being graded by AI; admits an
     * {@code exam-solution} job (limit, and consent for an external parser).
     */
    public void start(UUID examId) {
        Examination exam = access.requireExaminationForWrite(examId);
        if (exam.getSolutionFileUrl() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "Upload a model solution first.");
        }
        // An exam read from a PDF gets its solution read right after the parse; an exam created by
        // hand is never parsed and only needs tasks.
        if ("parsing".equals(exam.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                "The exam is still being read; its model solution is read right after it.");
        }
        if (tasks.countByExamId(examId) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "The exam has no tasks to attach the model solution to.");
        }
        ParserStrategy strategy = parserFor(exam);
        // Claim first, so a refused claim (a read is running) does not cost the caller a job.
        boolean stale = exam.solutionReadStale(OffsetDateTime.now());
        String previousStatus = stale ? "failed" : exam.getSolutionStatus();
        String previousError = stale ? Examination.SOLUTION_READ_INTERRUPTED : exam.getSolutionError();
        UUID runId = UUID.randomUUID();
        if (!claim(examId, runId, false)) {
            throw exams.findById(examId).map(e -> e.aiGradingRunning(OffsetDateTime.now())).orElse(false)
                ? aiGradingRunning()
                : new ApiException(HttpStatus.CONFLICT, "The model solution is already being read.");
        }
        UUID jobId;
        try {
            jobId = jobs.admit(MODULE, PURPOSE, exam.getCourseId(), StrategyModels.of(strategy));
        } catch (RuntimeException e) {
            exams.undoSolutionParsing(examId, runId, previousStatus, previousError);
            throw e;
        }
        sse.examUpdated(examId);
        // LlmJobs cannot take an admission back, so a read the pool refuses still counts as a job.
        if (!dispatch(examId, runId, exam.getSolutionFileUrl(), strategy, jobId)) {
            exams.undoSolutionParsing(examId, runId, previousStatus, previousError);
            sse.examUpdated(examId);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "The server is too busy to read the model solution. Please try again in a moment.");
        }
    }

    /**
     * Read the solution right after the exam itself was parsed, if one was uploaded: a re-parse
     * replaces the tasks, so their reference answers are read again. A read still running for the
     * replaced tasks is taken over; it then writes nothing. Runs in the parse's job, whose user (and
     * consent) the background thread carries.
     */
    public void startAfterExamParse(UUID examId, UUID parseJobId) {
        try {
            Examination exam = exams.findById(examId).orElse(null);
            UUID runId = UUID.randomUUID();
            if (exam == null || exam.getSolutionFileUrl() == null || !claim(examId, runId, true)) {
                return;
            }
            sse.examUpdated(examId);
            if (!dispatch(examId, runId, exam.getSolutionFileUrl(), parserFor(exam), parseJobId)) {
                finish(examId, runId, ERR_BUSY);
            }
        } catch (RuntimeException e) {
            // Never fail the exam parse that called this; the solution can still be read by hand.
            log.warn("solution[{}] could not start after the exam parse: {}", examId, AiExceptions.describe(e));
        }
    }

    /** The exam's parser, or the default one if it was retired. */
    static ParserStrategy parserFor(Examination exam) {
        ParserStrategy strategy = ParserStrategies.resolve(exam.getParserModel());
        return strategy.providerKind() == ProviderKind.RETIRED
            ? ParserStrategies.resolve(ParserStrategies.DEFAULT_ID) : strategy;
    }

    /**
     * Claim the exam's solution read for {@code runId}; a read that never finished is taken over, any
     * running read with {@code takeOver}. Refused while an AI grading run holds the exam.
     */
    private boolean claim(UUID examId, UUID runId, boolean takeOver) {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime cutoff = takeOver ? now : now.minus(Examination.SOLUTION_READ_STALE_AFTER);
        return exams.startSolutionParsing(examId, runId, now, cutoff, now.minus(Examination.AI_GRADING_STALE_AFTER)) > 0;
    }

    /** Queue the read; false when the pool refuses it (the claim is then still recorded). */
    private boolean dispatch(UUID examId, UUID runId, String path, ParserStrategy strategy, UUID jobId) {
        try {
            CompletableFuture.runAsync(OrgContext.wrap(() -> run(examId, runId, path, strategy, jobId)), executor);
            return true;
        } catch (RejectedExecutionException e) {
            log.error("solution[{}] could not be queued: {}", examId, e.toString());
            return false;
        }
    }

    void run(UUID examId, UUID runId, String path, ParserStrategy strategy, UUID jobId) {
        try {
            // The lease counts from here, not from the claim: time in the pool's queue is not reading.
            if (!renew(examId, runId)) {
                return;
            }
            byte[] pdf = storage.download(BUCKET, path);
            if (pdf == null) {
                finish(examId, runId, ERR_OPEN);
                return;
            }
            Integer pages = pageCounter.pageCount(pdf);
            if (pages == null || pages == 0 || pages > MAX_PAGES) {
                finish(examId, runId, ERR_PAGES);
                return;
            }
            List<TaskBlock> taskList = tasks.findByExamIdOrderByPositionAsc(examId);
            if (taskList.isEmpty()) {
                finish(examId, runId, ERR_NO_TASKS);
                return;
            }
            Map<UUID, String> answers = read(examId, runId, strategy, taskList, pdf, jobId);
            // Models skip tasks now and then on a long task list. Ask once more for the tasks still
            // without an answer, on their own, so a skip does not cost those tasks their reference.
            List<TaskBlock> missing = taskList.stream().filter(t -> !answers.containsKey(t.getId())).toList();
            String partialError = null;
            if (!missing.isEmpty() && missing.size() < taskList.size()) {
                try {
                    answers.putAll(read(examId, runId, strategy, missing, pdf, jobId));
                } catch (RuntimeException e) {
                    // The first pass's answers are good: keep them and report the rest as missing.
                    log.warn("solution[{}] second pass for {} skipped tasks failed: {}",
                        examId, missing.size(), AiExceptions.describe(e));
                    partialError = partial(missing.size());
                }
            }
            int written = 0;
            for (Map.Entry<UUID, String> a : answers.entrySet()) {
                written += tasks.updateReferenceAnswer(a.getKey(), examId, runId, a.getValue());
            }
            log.info("solution[{}] read with {}: {} of {} tasks got a reference answer",
                examId, strategy.id(), written, taskList.size());
            if (written > 0) {
                sse.tasksUpdated(examId);
            }
            if (written == 0) {
                finish(examId, runId, ERR_NO_MATCH);
            } else if (finish(examId, runId, "done", partialError)) {
                // A solve that finished during the read could not start its AI grading (and earlier
                // AI grades went by the old reference answers): grade now, if the exam is in grading.
                aiGrading.startAfterSolutionRead(examId, jobId);
            }
        } catch (ConsentRequiredException e) {
            finish(examId, runId, ERR_CONSENT);
        } catch (AiExceptions.RateLimitException | AiExceptions.PaymentRequiredException
                 | AiExceptions.ProviderException e) {
            // Not the message: a provider error carries the provider's response body.
            log.error("solution[{}] model call failed: {}", examId, AiExceptions.describe(e));
            finish(examId, runId, ERR_AI);
        } catch (RuntimeException e) {
            log.error("solution[{}] failed: {}", examId, AiExceptions.describe(e));
            finish(examId, runId, ERR_UNEXPECTED);
        } catch (Error e) {
            // Record the outcome even here, or the exam would show "reading" until it goes stale. Log
            // it first: the background task swallows what it rethrows.
            log.error("solution[{}] failed with {}", examId, e.getClass().getName());
            finish(examId, runId, ERR_UNEXPECTED);
            throw e;
        }
    }

    /** Renew the read's lease; false once a new upload or a later read took over. */
    private boolean renew(UUID examId, UUID runId) {
        return exams.renewSolutionParsing(examId, runId, OffsetDateTime.now()) > 0;
    }

    /**
     * One model call for {@code taskList}: the reference answers it found, by task id. Renews the
     * lease first, so each call (up to three attempts of 8 minutes) has the full stale window.
     */
    private Map<UUID, String> read(UUID examId, UUID runId, ParserStrategy strategy, List<TaskBlock> taskList,
                                   byte[] pdf, UUID jobId) {
        if (!renew(examId, runId)) {
            return new HashMap<>();
        }
        LlmResponse res = gateway.chat(LlmRequest.of(MODULE, PURPOSE, content(strategy, taskList, pdf))
            .withModel(StrategyModels.of(strategy))
            .withSystem(SolutionPrompts.SYSTEM_PROMPT)
            .withTool(new LlmContent.Tool(SolutionPrompts.TOOL_NAME, SolutionPrompts.TOOL_DESCRIPTION,
                SolutionPrompts.schema()))
            .withTemperature(0.0)
            .inJob(jobId));
        Set<UUID> ids = new HashSet<>();
        taskList.forEach(t -> ids.add(t.getId()));
        return new HashMap<>(SolutionPrompts.referenceAnswers(res.toolArgs(), ids));
    }

    private LlmContent.UserContent content(ParserStrategy strategy, List<TaskBlock> taskList, byte[] pdf) {
        List<LlmContent.ContentPart> parts = new ArrayList<>();
        parts.add(new LlmContent.TextPart(SolutionPrompts.taskList(taskList)));
        if (strategy.pdfMode() == ParserStrategy.PdfMode.RASTERIZE) {
            for (byte[] png : rasterizer.rasterize(pdf, RASTERIZE_DPI)) {
                parts.add(new LlmContent.ImageUrlPart("data:image/png;base64," + Base64.getEncoder().encodeToString(png)));
            }
        } else {
            parts.add(new LlmContent.FilePart("solution.pdf", Base64.getEncoder().encodeToString(pdf), "application/pdf"));
        }
        return new LlmContent.MultipartContent(parts);
    }

    /** The read failed with a user-facing {@code error}. */
    private void finish(UUID examId, UUID runId, String error) {
        finish(examId, runId, "failed", error);
    }

    /**
     * Record the outcome of read {@code runId}; {@code error} may accompany {@code done} for a partial
     * read. Best-effort: a failed status write must not escape the worker. True when this read still
     * owned the exam and its outcome was written.
     */
    private boolean finish(UUID examId, UUID runId, String status, String error) {
        try {
            boolean recorded = exams.finishSolutionParsing(examId, runId, status, error) > 0;
            sse.examUpdated(examId);
            return recorded;
        } catch (RuntimeException e) {
            log.error("solution[{}] could not record its outcome: {}", examId, e.toString());
            return false;
        }
    }
}
