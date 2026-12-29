package io.kbserver.index;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.kbserver.chat.StubHttpServer;
import io.kbserver.chat.StubHttpServer.Request;
import io.kbserver.chat.StubHttpServer.Response;

/** Embedding APIs for tests: the vector of a text counts its letters, so like texts are close. */
final class EmbeddingStubs {

    static final String OPENROUTER_PATH = "/embeddings";
    static final String OLLAMA_PATH = "/api/embed";
    private static final ObjectMapper JSON = new ObjectMapper();

    private EmbeddingStubs() {
    }

    static StubHttpServer openRouter() {
        return new StubHttpServer().handle(EmbeddingStubs::openRouterAnswer);
    }

    static StubHttpServer ollama() {
        return new StubHttpServer().handle(r -> r.path().equals(OLLAMA_PATH)
                ? json(200, "{\"model\":\"stub\",\"embeddings\":[" + String.join(",", vectors(r)) + "]}")
                : json(404, "{\"error\":\"not found\"}"));
    }

    /** OpenRouter's answer, with the vectors in reverse order: only 'index' says which text each belongs to. */
    static Response openRouterAnswer(Request request) {
        return openRouterAnswer(request, 0);
    }

    static Response openRouterAnswer(Request request, int missing) {
        List<String> vectors = vectors(request);
        List<String> data = new ArrayList<>();
        for (int i = vectors.size() - 1; i >= missing; i--) {
            data.add("{\"object\":\"embedding\",\"index\":" + i + ",\"embedding\":" + vectors.get(i) + "}");
        }
        return json(200, "{\"object\":\"list\",\"model\":\"stub\",\"data\":[" + String.join(",", data)
                + "],\"usage\":{\"prompt_tokens\":1,\"total_tokens\":1}}");
    }

    static Response json(int status, String body) {
        return new Response(status, "application/json", body);
    }

    static Function<Request, Response> failing(int status, String body) {
        return r -> json(status, body);
    }

    static JsonNode body(Request request) {
        try {
            return JSON.readTree(request.body());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    static List<String> texts(Request request) {
        List<String> texts = new ArrayList<>();
        body(request).path("input").forEach(t -> texts.add(t.asText()));
        return texts;
    }

    static float[] vector(String text) {
        float[] v = new float[27];
        v[26] = 1;
        text.toLowerCase(Locale.ROOT).chars().filter(c -> c >= 'a' && c <= 'z').forEach(c -> v[c - 'a']++);
        return v;
    }

    private static List<String> vectors(Request request) {
        return texts(request).stream().map(t -> java.util.Arrays.toString(vector(t))).toList();
    }
}
