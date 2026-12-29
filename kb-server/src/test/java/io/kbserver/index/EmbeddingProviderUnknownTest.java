package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import io.kbserver.chat.StubHttpServer;
import io.kbserver.kb.KnowledgeBaseTools;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** An unknown provider: the server starts, asks nobody for embeddings, searches by keyword and says why. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "spring.autoconfigure.exclude=org.springframework.ai.model.ollama.autoconfigure.OllamaChatAutoConfiguration",
        "knowledge.index.embeddings.enabled=true",
        "knowledge.index.embeddings.provider=openai",
        "knowledge.index.embeddings.openrouter.api-key=or-key",
})
@ActiveProfiles({"test", "dev"})
@ExtendWith(OutputCaptureExtension.class)
class EmbeddingProviderUnknownTest {

    static final StubHttpServer ANY = new StubHttpServer();

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) {
        registry.add("knowledge.index.embeddings.openrouter.base-url", ANY::url);
        registry.add("spring.ai.ollama.base-url", ANY::url);
    }

    @AfterAll
    static void stop() {
        ANY.close();
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    KnowledgeBaseTools tools;

    @Test
    void startsWithKeywordSearch(CapturedOutput output) {
        assertThat(context.getBeansOfType(EmbeddingModel.class)).isEmpty();
        assertThat(tools.searchKnowledgeBase("late fees", 5, null, null, null, null))
                .contains("Mode: BM25 keyword only", "late-fees.md");
        assertThat(ANY.requests).isEmpty();
        assertThat(output.getAll().lines().filter(l -> l.contains("WARN") && l.contains("[Index]")))
                .singleElement().asString().contains("Unknown embedding provider 'openai': use ollama or openrouter");
    }
}
