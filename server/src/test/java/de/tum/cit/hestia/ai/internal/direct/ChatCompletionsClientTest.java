package de.tum.cit.hestia.ai.internal.direct;

import de.tum.cit.hestia.ai.AiExceptions;
import de.tum.cit.hestia.ai.LlmContent;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Request and response shapes for external models relayed through Logos (Chat Completions). */
class ChatCompletionsClientTest {

    private static final LlmContent.Tool TOOL = new LlmContent.Tool(
        "submit_answers",
        "Submit answers.",
        Map.of("type", "object", "properties", Map.of("answers", Map.of("type", "array")))
    );

    @Test
    @SuppressWarnings("unchecked")
    void forcesTheToolAndSendsSystemAndUser() {
        Map<String, Object> body = ChatCompletionsClient.buildBody(
            "eu/gpt-5.5",
            new DirectProvider.ChatRequest("system", new LlmContent.TextContent("solve this"), TOOL));

        assertThat(body.get("model")).isEqualTo("eu/gpt-5.5");
        assertThat(body.get("tool_choice"))
            .isEqualTo(Map.of("type", "function", "function", Map.of("name", "submit_answers")));
        Map<String, Object> tool = ((List<Map<String, Object>>) body.get("tools")).getFirst();
        assertThat(tool).containsEntry("type", "function");
        assertThat((Map<String, Object>) tool.get("function"))
            .containsEntry("name", "submit_answers")
            .containsEntry("parameters", TOOL.schema());

        List<Map<String, Object>> messages = (List<Map<String, Object>>) body.get("messages");
        assertThat(messages.getFirst()).containsEntry("role", "system").containsEntry("content", "system");
        List<Map<String, Object>> content = (List<Map<String, Object>>) messages.get(1).get("content");
        assertThat(content.getFirst()).containsEntry("type", "text").containsEntry("text", "solve this");
        // Every solve runs at the provider's default reasoning depth.
        assertThat(body).doesNotContainKeys("reasoning_effort", "thinking");
    }

    @Test
    void sendsTheRequestsTemperatureAndNoneWithout() {
        Map<String, Object> body = ChatCompletionsClient.buildBody("Qwen/Qwen4-35B-A3B",
            new DirectProvider.ChatRequest(null, new LlmContent.TextContent("read this"), TOOL, 0.0, null));
        assertThat(body).containsEntry("temperature", 0.0);

        assertThat(ChatCompletionsClient.buildBody("eu/gpt-5.5",
            new DirectProvider.ChatRequest(null, new LlmContent.TextContent("read this"), TOOL)))
            .doesNotContainKey("temperature");
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsImagesAndPdfsAsContentParts() {
        Map<String, Object> body = ChatCompletionsClient.buildBody(
            "eu/claude-opus-4-8",
            new DirectProvider.ChatRequest(null, new LlmContent.MultipartContent(List.of(
                new LlmContent.TextPart("Extract the exam."),
                new LlmContent.ImageUrlPart("data:image/png;base64,iVBO"),
                new LlmContent.FilePart("exam.pdf", "JVBERi0x", "application/pdf"))), TOOL));

        List<Map<String, Object>> messages = (List<Map<String, Object>>) body.get("messages");
        assertThat(messages).hasSize(1);
        List<Map<String, Object>> content = (List<Map<String, Object>>) messages.getFirst().get("content");
        assertThat(content.get(1)).containsEntry("type", "image_url")
            .containsEntry("image_url", Map.of("url", "data:image/png;base64,iVBO"));
        assertThat(content.get(2)).containsEntry("type", "file");
        assertThat((Map<String, Object>) content.get(2).get("file"))
            .containsEntry("filename", "exam.pdf")
            .containsEntry("file_data", "data:application/pdf;base64,JVBERi0x");
    }

    @Test
    void parsesTheToolCallAndUsage() {
        String json = """
            {"model":"eu/gpt-5.5","choices":[{"message":{"role":"assistant","content":null,
               "tool_calls":[{"type":"function","function":{"name":"submit_answers","arguments":"{\\"answers\\":[]}"}}]}}],
             "usage":{"prompt_tokens":7,"completion_tokens":3}}
            """;
        DirectProvider.ChatResponse res = ChatCompletionsClient.parseResponse(json, "requested", "openai");

        assertThat(res.toolArgs()).containsEntry("answers", List.of());
        assertThat(res.model()).isEqualTo("eu/gpt-5.5");
        assertThat(res.usage().promptTokens()).isEqualTo(7);
        assertThat(res.usage().totalTokens()).isEqualTo(10);
    }

    @Test
    void rejectsAnswersWithoutToolCallOrWithBrokenArguments() {
        assertThatThrownBy(() -> ChatCompletionsClient.parseResponse(
            "{\"choices\":[{\"message\":{\"content\":\"plain text\"}}]}", "m", "openai"))
            .isInstanceOf(AiExceptions.MalformedModelOutputException.class);
        assertThatThrownBy(() -> ChatCompletionsClient.parseResponse("{\"choices\":[]}", "m", "openai"))
            .isInstanceOf(AiExceptions.MalformedModelOutputException.class);
        assertThatThrownBy(() -> ChatCompletionsClient.parseResponse(
            "{\"choices\":[{\"message\":{\"tool_calls\":[{\"function\":{\"arguments\":\"{oops\"}}]}}]}", "m", "openai"))
            .isInstanceOf(AiExceptions.MalformedModelOutputException.class);
    }

    /** Tool arguments carry exam content; an error message (which ends up in the log) must not. */
    @Test
    void brokenArgumentsAreNotQuotedInTheError() {
        assertThatThrownBy(() -> ChatCompletionsClient.parseResponse(
            "{\"choices\":[{\"message\":{\"tool_calls\":[{\"function\":{\"arguments\":\"{secret exam answer\"}}]}}]}",
            "m", "openai"))
            .isInstanceOf(AiExceptions.MalformedModelOutputException.class)
            .hasMessageNotContaining("secret");
        assertThatThrownBy(() -> ChatCompletionsClient.parseResponse("secret exam answer", "m", "openai"))
            .hasMessageNotContaining("secret");
    }
}
