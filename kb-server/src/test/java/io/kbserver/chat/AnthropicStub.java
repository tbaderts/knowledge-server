package io.kbserver.chat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Anthropic's Messages API ({@code POST /v1/messages}, streamed as server-sent events): the first
 * request is answered with one tool call, every later one with text.
 */
final class AnthropicStub {

    private AnthropicStub() {
    }

    static StubHttpServer toolCallThenText(String tool, String inputJson, String text) {
        AtomicInteger calls = new AtomicInteger();
        return new StubHttpServer().handle(r -> {
            if (!r.path().endsWith("/messages")) {
                return new StubHttpServer.Response(404, "application/json", "{\"type\":\"error\",\"error\":{\"type\":\"not_found_error\",\"message\":\"no\"}}");
            }
            return calls.getAndIncrement() == 0
                    ? sse(List.of(
                            start(),
                            event("content_block_start", "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"tool_use\",\"id\":\"toolu_01\",\"name\":\"" + tool + "\",\"input\":{}}}"),
                            event("content_block_delta", "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":" + quote(inputJson) + "}}"),
                            event("content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}"),
                            stop("tool_use")))
                    : sse(List.of(
                            start(),
                            event("content_block_start", "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}"),
                            event("content_block_delta", "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":" + quote(text) + "}}"),
                            event("content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}"),
                            stop("end_turn")));
        });
    }

    /** An authentication failure whose message echoes the key it was given, as a careless provider might. */
    static StubHttpServer rejectingTheKey() {
        return new StubHttpServer().handle(r -> new StubHttpServer.Response(401, "application/json",
                "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key: "
                        + r.header("x-api-key") + "\"}}"));
    }

    private static String start() {
        return event("message_start", "{\"type\":\"message_start\",\"message\":{\"id\":\"msg_01\",\"type\":\"message\",\"role\":\"assistant\","
                + "\"model\":\"claude-haiku-5-5\",\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,"
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":1}}}");
    }

    private static String stop(String reason) {
        return event("message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"" + reason + "\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":5}}")
                + event("message_stop", "{\"type\":\"message_stop\"}");
    }

    private static String event(String name, String data) {
        return "event: " + name + "\ndata: " + data + "\n\n";
    }

    private static StubHttpServer.Response sse(List<String> events) {
        return new StubHttpServer.Response(200, "text/event-stream", String.join("", events));
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
