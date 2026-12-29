package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import io.kbserver.chat.StubHttpServer;
import io.kbserver.kb.KnowledgeBaseTools;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Without a provider setting, embeddings come from Ollama as before, even when an OpenRouter key exists. */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.ai.model.ollama.autoconfigure.OllamaChatAutoConfiguration",
        "spring.ai.ollama.embedding.options.model=mxbai-embed-large",
        "knowledge.index.embeddings.enabled=true",
        "knowledge.index.embeddings.openrouter.api-key=or-key",
})
@ActiveProfiles("test")
class EmbeddingProviderOllamaTest {

    static final StubHttpServer OLLAMA = EmbeddingStubs.ollama();
    static final StubHttpServer OPENROUTER = EmbeddingStubs.openRouter();

    @TempDir
    static Path cache;

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.ollama.base-url", OLLAMA::url);
        registry.add("knowledge.index.embeddings.openrouter.base-url", OPENROUTER::url);
        registry.add("knowledge.index.cache-dir", cache::toString);
    }

    @AfterAll
    static void stop() {
        OLLAMA.close();
        OPENROUTER.close();
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    KnowledgeBaseTools tools;

    @Test
    void defaultProviderAsksOllama() {
        assertThat(context.getBeansOfType(EmbeddingModel.class).values())
                .singleElement().isInstanceOf(OllamaEmbeddingModel.class);
        assertThat(OLLAMA.requestsTo("/api/embed")).as("indexing").isNotEmpty()
                .allSatisfy(r -> assertThat(EmbeddingStubs.body(r).path("model").asText()).isEqualTo("mxbai-embed-large"));

        assertThat(tools.searchKnowledgeBase("late fees", 5, null, null, null, null)).contains("Mode: hybrid", "semantic #");

        assertThat(EmbeddingStubs.texts(OLLAMA.requestsTo("/api/embed").getLast()))
                .containsExactly("Represent this sentence for searching relevant passages: late fees");
        assertThat(OPENROUTER.requests).isEmpty();
    }
}
