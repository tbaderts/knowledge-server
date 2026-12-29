package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import io.kbserver.chat.StubHttpServer;
import io.kbserver.kb.KnowledgeBaseTools;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** OpenRouter rejects the key and repeats it in its answer: search is keyword only and the key shows up nowhere. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "knowledge.index.embeddings.enabled=true",
        "knowledge.index.embeddings.provider=openrouter",
        "knowledge.index.embeddings.openrouter.api-key=or-secret-key-321",
})
@ActiveProfiles({"test", "dev"})
@ExtendWith(OutputCaptureExtension.class)
class EmbeddingProviderOpenRouterKeyTest {

    static final String KEY = "or-secret-key-321";
    static final StubHttpServer OPENROUTER = new StubHttpServer().handle(
            EmbeddingStubs.failing(401, "{\"error\":{\"code\":401,\"message\":\"Bad key " + KEY + "\"}}"));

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
    void keyNeverLeaks(CapturedOutput output) {
        assertThat(OPENROUTER.requests).as("one request while indexing").hasSize(1);
        assertThat(tools.searchKnowledgeBase("late fees", 5, null, null, null, null))
                .contains("Mode: BM25 keyword only", "late-fees.md");
        assertThat(output.getAll()).contains("OpenRouter answered HTTP 401: check OPENROUTER_API_KEY");
        EmbeddingKeyLeaks.assertNone(KEY, output, tools, WebTestClient.bindToApplicationContext(context).build());
    }
}
