package de.tum.cit.hestia.ai.internal.direct;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.LlmContent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;

/**
 * OpenAI-compatible Chat Completions shapes with forced function-tool output, as the Logos gateway
 * speaks them. Used for every Logos call with a tool: Logos' own models and the external models it relays
 * to their provider. Transport, retry, limits and error mapping live in {@link ProviderHttpCaller}.
 */
final class ChatCompletionsClient {

    private static final ObjectMapper MAPPER = JsonMapper.builderWithJackson2Defaults().build();
    private static final int MAX_COMPLETION_TOKENS = 16_000;

    static ProviderHttpCaller.Adapter adapter(String completionsPath) {
        return new ProviderHttpCaller.Adapter() {
            @Override public String path(String model) { return completionsPath; }

            @Override public void applyHeaders(HttpHeaders headers, String apiKey) {
                headers.setBearerAuth(apiKey);
            }

            @Override public Map<String, Object> buildBody(String model, DirectProvider.ChatRequest req) {
                return ChatCompletionsClient.buildBody(model, req);
            }

            @Override public DirectProvider.ChatResponse parseResponse(String json, String requestedModel, String providerName) {
                return ChatCompletionsClient.parseResponse(json, requestedModel, providerName);
            }
        };
    }

    private ChatCompletionsClient() {}

    static Map<String, Object> buildBody(String model, DirectProvider.ChatRequest req) {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", req.tool().name());
        function.put("description", req.tool().description());
        function.put("parameters", req.tool().schema());

        List<Map<String, Object>> messages = new ArrayList<>(2);
        if (req.systemPrompt() != null && !req.systemPrompt().isBlank()) {
            messages.add(Map.of("role", "system", "content", req.systemPrompt()));
        }
        messages.add(Map.of("role", "user", "content", toContent(req.userContent())));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("max_completion_tokens", MAX_COMPLETION_TOKENS);
        if (req.temperature() != null) {
            body.put("temperature", req.temperature());
        }
        body.put("messages", messages);
        body.put("tools", List.of(Map.of("type", "function", "function", function)));
        body.put("tool_choice", Map.of("type", "function", "function", Map.of("name", req.tool().name())));
        return body;
    }

    private static List<Map<String, Object>> toContent(LlmContent.UserContent uc) {
        List<Map<String, Object>> parts = new ArrayList<>();
        switch (uc) {
            case LlmContent.TextContent t -> parts.add(Map.of("type", "text", "text", t.text()));
            case LlmContent.MultipartContent m -> {
                for (LlmContent.ContentPart p : m.parts()) {
                    switch (p) {
                        case LlmContent.TextPart tp -> parts.add(Map.of("type", "text", "text", tp.text()));
                        case LlmContent.ImageUrlPart ip ->
                                parts.add(Map.of("type", "image_url", "image_url", Map.of("url", ip.url())));
                        case LlmContent.FilePart fp -> {
                            Map<String, Object> file = new LinkedHashMap<>();
                            file.put("filename", fp.filename());
                            file.put("file_data", dataUrl(fp.mediaType(), fp.fileData()));
                            parts.add(Map.of("type", "file", "file", file));
                        }
                    }
                }
            }
        }
        return parts;
    }

    private static String dataUrl(String mediaType, String data) {
        if (data != null && data.startsWith("data:")) return data;
        String mime = mediaType == null || mediaType.isBlank() ? "application/octet-stream" : mediaType;
        return "data:" + mime + ";base64," + (data == null ? "" : data);
    }

    @SuppressWarnings("unchecked")
    static DirectProvider.ChatResponse parseResponse(String json, String requestedModel, String providerName) {
        try {
            Map<String, Object> root = MAPPER.readValue(json, new TypeReference<>() {});
            String actualModel = root.get("model") instanceof String m ? m : requestedModel;
            List<Map<String, Object>> choices = (List<Map<String, Object>>) root.get("choices");
            if (choices == null || choices.isEmpty()) {
                throw new AiExceptions.MalformedModelOutputException("Logos returned no choices");
            }
            Map<String, Object> message = (Map<String, Object>) choices.getFirst().get("message");
            List<Map<String, Object>> toolCalls = message == null ? null : (List<Map<String, Object>>) message.get("tool_calls");
            Map<String, Object> function = toolCalls == null || toolCalls.isEmpty()
                    ? null : (Map<String, Object>) toolCalls.getFirst().get("function");
            String argsStr = function == null ? null : (String) function.get("arguments");
            if (argsStr == null || argsStr.isBlank()) {
                throw new AiExceptions.MalformedModelOutputException("Logos did not return a tool call");
            }

            Map<String, Object> args;
            try {
                args = MAPPER.readValue(argsStr, new TypeReference<>() {});
            } catch (Exception e) {
                // The arguments are exam content (answers, solutions): never put them into a message that is logged.
                throw new AiExceptions.MalformedModelOutputException(
                    "Logos returned invalid JSON in tool args (" + argsStr.length() + " chars)");
            }
            return new DirectProvider.ChatResponse(args, actualModel, providerName, parseUsage(root.get("usage")));
        } catch (AiExceptions.ProviderException e) {
            throw e;
        } catch (Exception e) {
            // A parser message can quote the response, i.e. exam content: name the error type only.
            throw new AiExceptions.MalformedModelOutputException(
                "Failed to parse Logos response (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static DirectProvider.Usage parseUsage(Object usageObj) {
        if (!(usageObj instanceof Map<?, ?> usage)) return null;
        Integer prompt = asInt(usage.get("prompt_tokens"));
        Integer completion = asInt(usage.get("completion_tokens"));
        Integer total = asInt(usage.get("total_tokens"));
        if (total == null && prompt != null && completion != null) total = prompt + completion;
        return new DirectProvider.Usage(prompt, completion, total);
    }

    private static Integer asInt(Object v) {
        return v instanceof Number n ? n.intValue() : null;
    }
}
