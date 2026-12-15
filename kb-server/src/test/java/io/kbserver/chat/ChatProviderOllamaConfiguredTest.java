package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Configured Ollama context size and thinking are what is sent. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "spring.autoconfigure.exclude=org.springframework.ai.model.ollama.autoconfigure.OllamaEmbeddingAutoConfiguration",
        "knowledge.chat.enabled=true",
        "knowledge.chat.provider=ollama",
        "spring.ai.ollama.chat.options.num-ctx=4096",
        "spring.ai.ollama.chat.options.think-option=true",
})
@ActiveProfiles({"test", "dev"})
class ChatProviderOllamaConfiguredTest {

    static final StubHttpServer OLLAMA = OllamaStub.answering("ok");

    @DynamicPropertySource
    static void ollama(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.ollama.base-url", OLLAMA::url);
    }

    @AfterAll
    static void stop() {
        OLLAMA.close();
    }

    @Autowired
    KnowledgeChatService chat;

    @Test
    void sendsConfiguredValues() throws Exception {
        chat.chat(List.of(new ChatMessage("user", "hi"))).collectList().block();
        JsonNode request = new ObjectMapper().readTree(OLLAMA.requestsTo("/api/chat").getLast().body());
        assertThat(request.path("options").path("num_ctx").asInt()).isEqualTo(4096);
        assertThat(request.path("think").asBoolean()).isTrue();
    }
}
