package de.tum.cit.hestia.assessment.solve;

import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.LlmContent;
import de.tum.cit.hestia.ai.LlmGateway;
import de.tum.cit.hestia.ai.LlmRequest;
import de.tum.cit.hestia.ai.LlmResponse;
import de.tum.cit.hestia.ai.ModelRef;
import de.tum.cit.hestia.assessment.ai.StrategyModels;
import de.tum.cit.hestia.assessment.error.ApiException;
import de.tum.cit.hestia.assessment.examination.Examination;
import de.tum.cit.hestia.assessment.section.Section;
import de.tum.cit.hestia.assessment.section.SectionBlock;
import de.tum.cit.hestia.assessment.taskblock.TaskBlock;
import de.tum.cit.hestia.assessment.taskblock.AIAnswer;
import de.tum.cit.hestia.assessment.taskblock.AnswerOption;
import de.tum.cit.hestia.assessment.section.SectionBlockRepository;
import de.tum.cit.hestia.assessment.section.SectionFigure;
import de.tum.cit.hestia.assessment.section.SectionFigureRepository;
import de.tum.cit.hestia.assessment.section.SectionRepository;
import de.tum.cit.hestia.assessment.storage.StorageService;
import de.tum.cit.hestia.assessment.taskblock.AIAnswerRepository;
import de.tum.cit.hestia.assessment.taskblock.TaskBlockRepository;
import de.tum.cit.hestia.assessment.prompts.Prompts;
import de.tum.cit.hestia.assessment.sse.SseHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Machinery shared by {@link SolveSectionService} and {@link SolveTaskBlockService}:
 * prompt-context assembly, the submit_answers tool call with transient-error
 * retry, answer mapping, and the atomic replace-answers-and-invalidate-grades
 * write. Solving one task is solving a section restricted to a one-task
 * subset, so both services delegate everything but their orchestration here.
 */
@Component
class SolveCore {

    private static final Logger log = LoggerFactory.getLogger(SolveCore.class);
    private static final String FIGURE_BUCKET = "exam-figures";

    /**
     * Caps on what one section may attach. Images are base64-inflated by a third
     * into a single request, so an exam with a screenshot on every block could
     * otherwise build a payload no provider will accept.
     */
    private static final int MAX_FIGURES = 8;
    private static final long MAX_FIGURE_BYTES = 12L * 1024 * 1024;

    private final SectionRepository sectionRepository;
    private final SectionBlockRepository sectionBlockRepository;
    private final SectionFigureRepository sectionFigureRepository;
    private final StorageService storage;
    private final AIAnswerRepository taskAnswerRepository;
    private final TaskBlockRepository taskRepository;
    private final TransactionTemplate txTemplate;
    private final SseHub sse;
    private final LlmGateway gateway;

    SolveCore(
        SectionRepository sectionRepository,
        SectionBlockRepository sectionBlockRepository,
        SectionFigureRepository sectionFigureRepository,
        StorageService storage,
        AIAnswerRepository taskAnswerRepository,
        TaskBlockRepository taskRepository,
        PlatformTransactionManager txManager,
        SseHub sse,
        LlmGateway gateway
    ) {
        this.sectionRepository = sectionRepository;
        this.sectionBlockRepository = sectionBlockRepository;
        this.sectionFigureRepository = sectionFigureRepository;
        this.storage = storage;
        this.taskAnswerRepository = taskAnswerRepository;
        this.taskRepository = taskRepository;
        this.txTemplate = new TransactionTemplate(txManager);
        this.sse = sse;
        this.gateway = gateway;
    }

    /** One figure image, labelled exactly as the section text refers to it. */
    record FigureImage(String label, byte[] bytes, String mimeType) {}

    record PromptContext(
        Prompts.SectionPromptInfo section,
        List<Prompts.BlockPromptInfo> blocks,
        List<FigureImage> figures
    ) {}

    static final String MODULE = "assessment";
    static final String PURPOSE = "exam-solve";

    /**
     * Who a solve's model calls are for: the model, the admitted job (null for a single section or
     * task solved straight from a request, which then runs as the logged-in user) and the exam's
     * course, if it has one.
     */
    record ModelCall(ModelRef model, UUID jobId, UUID courseId) {
        String providerName() {
            return StrategyModels.providerName(model.provider());
        }
    }

    record AskResult(List<Map<String, Object>> answers, String model) {}

    /**
     * Section + ordered context blocks for the prompt; the null section id is the
     * "_unassigned" bucket.
     *
     * <p>Figure bytes are loaded here, once per section, rather than in
     * {@link #askForAnswers}: that runs per task subset and retries once, so
     * loading there would re-read the same objects several times over.
     *
     * @param withFigures false for a solver model that cannot accept images, in
     *                    which case nothing is read from storage at all
     */
    PromptContext loadContext(UUID examId, UUID sectionId, boolean withFigures) {
        if (sectionId == null) {
            return new PromptContext(
                new Prompts.SectionPromptInfo("_unassigned", 0, "Unassigned"), List.of(), List.of());
        }
        Section sec = sectionRepository.findByIdAndExamId(sectionId, examId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Section not found"));
        List<SectionBlock> blockRows = sectionBlockRepository.findBySectionIdOrderByPositionAsc(sectionId);
        List<Prompts.BlockPromptInfo> blocks = new ArrayList<>();
        for (SectionBlock b : blockRows) {
            blocks.add(new Prompts.BlockPromptInfo(
                b.getId().toString(),
                b.getSectionId().toString(),
                b.getPosition(),
                b.getKind(),
                "figure".equals(b.getKind()) ? figureCaption(b) : b.getContent()
            ));
        }
        return new PromptContext(
            new Prompts.SectionPromptInfo(sec.getId().toString(), sec.getPosition(), sec.getName()),
            blocks,
            withFigures ? loadFigures(sec.getPosition(), blockRows) : List.of()
        );
    }

    /**
     * The author-facing caption of a figure block's image, falling back to the
     * block's own content (the parser's untouched {@code label — caption}) when
     * no image exists or it carries no caption. Runs even for solver models that
     * take no images: the caption is often the only description of a figure such
     * a model will ever get.
     */
    private String figureCaption(SectionBlock block) {
        return sectionFigureRepository.findByBlockIdOrderByPositionAsc(block.getId()).stream()
            .findFirst()
            .map(SectionFigure::getCaption)
            .filter(c -> !c.isBlank())
            .orElseGet(block::getContent);
    }

    /**
     * Resolves each figure block's image, numbered the way the prompt numbers it.
     * Blocks whose image is missing simply contribute nothing — the section text
     * still carries their placeholder and caption.
     */
    private List<FigureImage> loadFigures(int sectionPosition, List<SectionBlock> blockRows) {
        List<SectionBlock> figureBlocks = new ArrayList<>(blockRows.stream()
            .filter(b -> "figure".equals(b.getKind()))
            .toList());
        figureBlocks.sort(Comparator.comparingInt(SectionBlock::getPosition));

        List<FigureImage> out = new ArrayList<>();
        long budget = MAX_FIGURE_BYTES;
        int number = 0;
        for (SectionBlock block : figureBlocks) {
            number += 1;
            if (out.size() >= MAX_FIGURES) break;
            List<SectionFigure> figures =
                sectionFigureRepository.findByBlockIdOrderByPositionAsc(block.getId());
            if (figures.isEmpty()) continue;
            SectionFigure figure = figures.get(0);
            byte[] bytes;
            try {
                bytes = storage.download(FIGURE_BUCKET, figure.getStoragePath());
            } catch (RuntimeException e) {
                log.warn("solve: figure {} unreadable: {}", figure.getId(), e.toString());
                continue;
            }
            if (bytes == null || bytes.length == 0 || bytes.length > budget) continue;
            budget -= bytes.length;
            out.add(new FigureImage(
                Prompts.figureLabel(sectionPosition, number), bytes, mimeType(figure.getStoragePath())));
        }
        return out;
    }

    private static String mimeType(String path) {
        String lower = path == null ? "" : path.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/png";
    }

    String systemPrompt(Examination exam) {
        return Prompts.buildSystemPrompt(new Prompts.ExaminationPromptInfo(
            exam.getId().toString(),
            exam.getTitle(),
            null
        ));
    }

    Prompts.TaskBlockPromptInfo toTaskBlockInfo(TaskBlock t) {
        List<Prompts.AnswerOptionPromptInfo> opts = null;
        if (t.getOptions() != null) {
            opts = new ArrayList<>();
            for (AnswerOption o : t.getOptions()) {
                opts.add(new Prompts.AnswerOptionPromptInfo(o.id(), o.text()));
            }
        }
        return new Prompts.TaskBlockPromptInfo(
            t.getId().toString(),
            t.getSectionId() == null ? null : t.getSectionId().toString(),
            t.getPosition(),
            t.getType(),
            t.getPrompt(),
            opts,
            t.getPoints() == null ? null : t.getPoints().doubleValue()
        );
    }

    /**
     * One submit_answers tool call for the given task subset, with a single
     * retry on transient failures (payment-required always fails fast).
     */
    @SuppressWarnings("unchecked")
    AskResult askForAnswers(
        ModelCall call, String systemPrompt,
        PromptContext ctx, List<Prompts.TaskBlockPromptInfo> subset, String extraInstruction
    ) {
        String base = Prompts.buildSectionUserPrompt(ctx.section(), ctx.blocks(), subset);
        String userPrompt = extraInstruction == null ? base : base + "\n\n" + extraInstruction;
        LlmContent.UserContent content = userContent(userPrompt, ctx.figures());
        RuntimeException lastErr = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                LlmResponse res = gateway.chat(LlmRequest.of(MODULE, PURPOSE, content)
                    .forCourse(call.courseId())
                    .inJob(call.jobId())
                    .withModel(call.model())
                    .withSystem(systemPrompt)
                    .withTool(new LlmContent.Tool(
                        "submit_answers",
                        "Submit answers for every task in this section.",
                        Prompts.submitAnswersSchema()
                    )));
                Object raw = res.toolArgs().get("answers");
                List<Map<String, Object>> answers = (raw instanceof List<?> l)
                    ? new ArrayList<>((List<Map<String, Object>>) l)
                    : List.of();
                return new AskResult(resolveLabels(answers, subset), res.model());
            } catch (AiExceptions.PaymentRequiredException e) {
                throw e;
            } catch (RuntimeException e) {
                lastErr = e;
                if (!AiExceptions.isTransient(e) || attempt == 1) break;
                try { Thread.sleep(500L * (attempt + 1)); } catch (InterruptedException ignored) {}
            }
        }
        throw lastErr == null ? new RuntimeException("Unknown provider error") : lastErr;
    }

    private static final java.util.regex.Pattern TASK_LABEL =
        java.util.regex.Pattern.compile("^\\[?t(\\d+)\\]?$", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern OPTION_LABEL =
        java.util.regex.Pattern.compile("^\\(?([a-z])\\)?$", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * The prompt labels tasks "[t1]", "[t2]" ... (by position) and options "a)", "b)" ... next to
     * their ids, and some models answer with the label instead of the id. Map such labels back onto
     * the ids of {@code subset}; real ids and anything unknown pass through unchanged. Only the task
     * label itself ("t3", "[t3]") is mapped, never a bare number, which may mean the exam's own
     * numbering. When a task is answered twice (by label and by id), the first answer counts.
     */
    static List<Map<String, Object>> resolveLabels(
        List<Map<String, Object>> answers, List<Prompts.TaskBlockPromptInfo> subset
    ) {
        List<Prompts.TaskBlockPromptInfo> sorted = new ArrayList<>(subset);
        sorted.sort(java.util.Comparator.comparingInt(Prompts.TaskBlockPromptInfo::position));
        Set<String> ids = new HashSet<>();
        for (Prompts.TaskBlockPromptInfo t : sorted) ids.add(t.id());
        List<Map<String, Object>> out = new ArrayList<>(answers.size());
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> raw : answers) {
            if (raw == null) continue;
            Map<String, Object> a = new java.util.HashMap<>(raw);
            Prompts.TaskBlockPromptInfo task = null;
            if (a.get("task_id") instanceof String id) {
                String trimmed = id.trim();
                java.util.regex.Matcher m = TASK_LABEL.matcher(trimmed);
                if (!ids.contains(trimmed) && m.matches()) {
                    int n = Integer.parseInt(m.group(1));
                    if (n >= 1 && n <= sorted.size()) task = sorted.get(n - 1);
                } else {
                    for (Prompts.TaskBlockPromptInfo t : sorted) if (t.id().equals(trimmed)) task = t;
                }
                if (task != null) a.put("task_id", task.id());
            }
            if (task != null && task.options() != null && a.get("selected_option_ids") instanceof List<?> sel) {
                Set<String> optionIds = new HashSet<>();
                for (Prompts.AnswerOptionPromptInfo o : task.options()) optionIds.add(o.id());
                List<Object> mapped = new ArrayList<>();
                for (Object o : sel) {
                    if (o instanceof String s && !optionIds.contains(s.trim())) {
                        java.util.regex.Matcher m = OPTION_LABEL.matcher(s.trim());
                        if (m.matches()) {
                            int i = Character.toLowerCase(m.group(1).charAt(0)) - 'a';
                            if (i < task.options().size()) { mapped.add(task.options().get(i).id()); continue; }
                        }
                    }
                    mapped.add(o instanceof String s ? s.trim() : o);
                }
                a.put("selected_option_ids", mapped);
            }
            if (a.get("task_id") instanceof String id && !seen.add(id)) continue;
            out.add(a);
        }
        return out;
    }

    /**
     * Map one raw model answer onto a {@link AIAnswer} row, keeping only
     * option ids that actually exist on the task.
     */
    AIAnswer toAnswerRow(
        Prompts.TaskBlockPromptInfo task, UUID examId,
        Map<String, Object> answer, String providerName, String model
    ) {
        boolean isChoice = !"text".equals(task.type());
        Set<String> validOptionIds = new HashSet<>();
        if (task.options() != null) {
            for (Prompts.AnswerOptionPromptInfo o : task.options()) validOptionIds.add(o.id());
        }
        List<UUID> selected = new ArrayList<>();
        Object rawSelected = answer.get("selected_option_ids");
        if (isChoice && rawSelected instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof String s && validOptionIds.contains(s)) selected.add(UUID.fromString(s));
            }
        }

        AIAnswer row = new AIAnswer();
        row.setTaskId(UUID.fromString(task.id()));
        row.setExamId(examId);
        row.setSelectedOptionIds(selected);
        row.setAnswerText(isChoice ? null : asString(answer.get("answer_text")));
        row.setReasoning(asString(answer.get("reasoning")));
        row.setProvider(providerName);
        row.setModel(model);
        return row;
    }

    /**
     * Replace existing answers for the given tasks atomically. Task-row locks
     * serialize overlapping task/section solves, while disjoint sections remain
     * parallel. Deleting the old answer cascades its grade.
     */
    void replaceAnswers(UUID examId, List<AIAnswer> rows) {
        if (rows.isEmpty()) return;
        Map<UUID, AIAnswer> replacementByTask = new LinkedHashMap<>();
        for (AIAnswer row : rows) replacementByTask.putIfAbsent(row.getTaskId(), row);
        List<AIAnswer> replacements = List.copyOf(replacementByTask.values());
        List<UUID> lockedTaskIds = replacementByTask.keySet().stream().sorted().toList();
        txTemplate.executeWithoutResult(s -> {
            List<TaskBlock> locked = taskRepository.findAllByIdInForUpdate(lockedTaskIds);
            if (locked.size() != lockedTaskIds.size()) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Task not found");
            }
            taskAnswerRepository.deleteByTaskIdIn(lockedTaskIds);
            taskAnswerRepository.flush();
            taskAnswerRepository.saveAll(replacements);
        });
        sse.progress(examId);
    }

    private static String asString(Object v) {
        return v == null ? null : v.toString();
    }
    /**
     * The prompt, followed by each figure image immediately after a text part
     * naming it. The interleaved label is what lets the model tie an image to the
     * matching [Figure x.y] placeholder in the section text.
     */
    private static LlmContent.UserContent userContent(String prompt, List<FigureImage> figures) {
        if (figures == null || figures.isEmpty()) {
            return new LlmContent.TextContent(prompt);
        }
        List<LlmContent.ContentPart> parts = new ArrayList<>();
        parts.add(new LlmContent.TextPart(prompt));
        for (FigureImage f : figures) {
            parts.add(new LlmContent.TextPart(f.label() + ":"));
            parts.add(new LlmContent.ImageUrlPart(
                "data:" + f.mimeType() + ";base64," + Base64.getEncoder().encodeToString(f.bytes())));
        }
        return new LlmContent.MultipartContent(parts);
    }

}
