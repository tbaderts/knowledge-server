package io.kbserver.chat;

/** Ollama's {@code /api/chat}: one streamed answer, as newline-delimited JSON. */
final class OllamaStub {

    private OllamaStub() {
    }

    static StubHttpServer answering(String text) {
        return new StubHttpServer().handle(r -> r.path().equals("/api/chat")
                ? new StubHttpServer.Response(200, "application/x-ndjson",
                        "{\"model\":\"stub\",\"created_at\":\"2026-12-15T00:00:00Z\",\"message\":{\"role\":\"assistant\",\"content\":\""
                                + text + "\"},\"done\":false}\n"
                                + "{\"model\":\"stub\",\"created_at\":\"2026-12-15T00:00:01Z\",\"message\":{\"role\":\"assistant\",\"content\":\"\"},"
                                + "\"done\":true,\"done_reason\":\"stop\",\"total_duration\":1,\"prompt_eval_count\":1,\"eval_count\":1}\n")
                : new StubHttpServer.Response(404, "application/json", "{\"error\":\"not found\"}"));
    }
}
