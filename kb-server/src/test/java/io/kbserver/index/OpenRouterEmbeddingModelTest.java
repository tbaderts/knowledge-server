package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import io.kbserver.chat.StubHttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** One request to OpenRouter's embeddings endpoint, and how each kind of failure is reported. */
class OpenRouterEmbeddingModelTest {

    private static final String KEY = "or-secret-key-1";

    private final StubHttpServer server = EmbeddingStubs.openRouter();

    @AfterEach
    void stop() {
        server.close();
    }

    private OpenRouterEmbeddingModel model(String model, String key, String dataCollection) {
        KnowledgeIndexProperties.OpenRouter settings = new KnowledgeIndexProperties.OpenRouter();
        settings.setBaseUrl(server.url());
        settings.setApiKey(key);
        settings.setDataCollection(dataCollection);
        return new OpenRouterEmbeddingModel(settings, model);
    }

    private OpenRouterEmbeddingModel model() {
        return model("baai/bge-m3", KEY, "deny");
    }

    @Test
    void sendsTheConfiguredModelAndDataCollection() {
        List<float[]> vectors = model("other/model", " " + KEY + "\n", "allow").embed(List.of("aaa", "b"));

        // the stub answers in reverse order: vectors are put back by index
        assertThat(vectors).containsExactly(EmbeddingStubs.vector("aaa"), EmbeddingStubs.vector("b"));
        StubHttpServer.Request request = server.requestsTo("/embeddings").getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.header("Authorization")).isEqualTo("Bearer " + KEY);
        JsonNode body = EmbeddingStubs.body(request);
        assertThat(body.path("model").asText()).isEqualTo("other/model");
        assertThat(body.path("encoding_format").asText()).isEqualTo("float");
        assertThat(body.path("provider").path("data_collection").asText()).isEqualTo("allow");
        assertThat(EmbeddingStubs.texts(request)).containsExactly("aaa", "b");
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 402, 403, 404})
    void aRefusalIsARejection(int status) {
        server.handle(EmbeddingStubs.failing(status, "{\"error\":{\"message\":\"no " + KEY + "\"}}"));
        assertThatThrownBy(() -> model().embed("a"))
                .isInstanceOf(EmbeddingRejectedException.class)
                .hasMessageContaining(String.valueOf(status))
                .hasMessageNotContaining(KEY);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 413, 422})
    void refusedTextsAreReportedAsSuch(int status) {
        server.handle(EmbeddingStubs.failing(status, "{\"error\":{\"message\":\"no " + KEY + "\"}}"));
        assertThatThrownBy(() -> model().embed("a"))
                .isInstanceOf(RefusedTextsException.class)
                .hasMessageContaining(String.valueOf(status))
                .hasMessageNotContaining(KEY);
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 429, 500, 529})
    void anotherErrorIsNotARejection(int status) {
        server.handle(EmbeddingStubs.failing(status, "{\"error\":{\"message\":\"no " + KEY + "\"}}"));
        assertThatThrownBy(() -> model().embed("a"))
                .isNotInstanceOf(EmbeddingRejectedException.class)
                .hasMessageContaining(String.valueOf(status))
                .hasMessageNotContaining(KEY);
    }

    @Test
    void anAnswerWithoutAVectorForEachTextFails() {
        server.handle(r -> EmbeddingStubs.openRouterAnswer(r, 1));
        assertThatThrownBy(() -> model().embed(List.of("a", "b"))).hasMessageContaining("1 of 2");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"error\":{\"code\":502,\"message\":\"upstream or-secret-key-1\"}}",
            "{\"data\":[{\"index\":0,\"embedding\":[]}]}",
            "{\"data\":[{\"index\":7,\"embedding\":[1.0]}]}",
            "{\"data\":[{\"embedding\":[1.0]}]}",
            "{\"data\":[null]}",
            "not json or-secret-key-1",
            "",
    })
    void anUnusableAnswerFails(String body) {
        server.handle(EmbeddingStubs.failing(200, body));
        assertThatThrownBy(() -> model().embed("a"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OpenRouter")
                .hasMessageNotContaining(KEY);
    }

    @Test
    void aKeyThatIsNoHeaderValueIsNotRepeated() {
        assertThatThrownBy(() -> model("m", "or-secret\nkey", "deny").embed("a"))
                .hasMessageContaining("OpenRouter")
                .hasMessageNotContaining("or-secret");
    }

    @Test
    void anUnreachableServerFails() {
        server.close();
        assertThatThrownBy(() -> model().embed("a")).hasMessageContaining("not reachable");
    }

    @Test
    void theSettingsDoNotPrintTheKey() {
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        properties.getEmbeddings().getOpenrouter().setApiKey(KEY);
        assertThat(properties.toString()).doesNotContain(KEY);
    }
}
