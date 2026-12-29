package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import io.kbserver.chat.StubHttpServer;
import io.kbserver.kb.KnowledgeBaseTools;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** With provider openrouter and a key, and no other setting, search is hybrid through OpenRouter. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "knowledge.index.embeddings.enabled=true",
        "knowledge.index.embeddings.provider=openrouter",
        "OPENROUTER_API_KEY=or-secret-key-654",
})
@ActiveProfiles({"test", "dev"})
@ExtendWith(OutputCaptureExtension.class)
class EmbeddingProviderOpenRouterTest {

    static final String KEY = "or-secret-key-654";
    static final StubHttpServer OPENROUTER = EmbeddingStubs.openRouter();

    @TempDir
    static Path cache;

    @DynamicPropertySource
    static void openRouter(DynamicPropertyRegistry registry) {
        registry.add("knowledge.index.embeddings.openrouter.base-url", OPENROUTER::url);
        registry.add("knowledge.index.cache-dir", cache::toString);
    }

    @AfterAll
    static void stop() {
        OPENROUTER.close();
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    KnowledgeBaseTools tools;

    @Test
    void searchIsHybridThroughOpenRouter() {
        assertThat(context.getBeansOfType(EmbeddingModel.class).values())
                .singleElement().isInstanceOf(OpenRouterEmbeddingModel.class);
        List<StubHttpServer.Request> indexing = List.copyOf(OPENROUTER.requests);
        assertThat(indexing).isNotEmpty();
        assertThat(indexing.stream().flatMap(r -> EmbeddingStubs.texts(r).stream()))
                .anySatisfy(text -> assertThat(text).contains("Late"))
                .noneSatisfy(text -> assertThat(text).startsWith("Represent this sentence"));

        String answer = tools.searchKnowledgeBase("late fees", 5, null, null, null, null);

        assertThat(answer).contains("Mode: hybrid", "semantic #");
        assertThat(EmbeddingStubs.texts(OPENROUTER.requests.getLast())).containsExactly("late fees");
        assertThat(OPENROUTER.requests).allSatisfy(r -> {
            assertThat(r.path()).isEqualTo("/embeddings");
            assertThat(r.header("Authorization")).isEqualTo("Bearer " + KEY);
            JsonNode body = EmbeddingStubs.body(r);
            assertThat(body.path("model").asText()).isEqualTo("baai/bge-m3");
            assertThat(body.path("provider").path("data_collection").asText()).isEqualTo("deny");
        });
    }

    @Test
    void keyNeverLeaks(CapturedOutput output) {
        context.getBean(KnowledgeIndexService.class).rebuild();
        EmbeddingKeyLeaks.assertNone(KEY, output, tools, WebTestClient.bindToApplicationContext(context).build());
    }
}
