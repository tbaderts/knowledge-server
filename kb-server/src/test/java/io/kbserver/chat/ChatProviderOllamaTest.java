package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Without a provider setting, chat runs on Ollama, with the context size default and thinking left to the model. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "spring.autoconfigure.exclude=org.springframework.ai.model.ollama.autoconfigure.OllamaEmbeddingAutoConfiguration",
        "knowledge.chat.enabled=true",
        "knowledge.chat.model=qwen3:4b",
})
@ActiveProfiles({"test", "dev"})
class ChatProviderOllamaTest {

    static final StubHttpServer OLLAMA = OllamaStub.answering("Hello from the stub.");

    @DynamicPropertySource
    static void ollama(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.ollama.base-url", OLLAMA::url);
    }

    @AfterAll
    static void stop() {
        OLLAMA.close();
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    KnowledgeChatService chat;

    @Test
    void ollamaIsTheDefaultProvider() {
        assertThat(context.getBeansOfType(ChatModel.class).values())
                .singleElement().isInstanceOf(OllamaChatModel.class);
        assertThat(chat.status()).isEqualTo(new ChatStatus(true, "ollama", "qwen3:4b", null));
    }

    @Test
    void sendsContextSizeAndLeavesThinkingToTheModel() throws Exception {
        List<ChatEvent> events = chat.chat(List.of(new ChatMessage("user", "hi"))).collectList().block();
        assertThat(events).last().isEqualTo(new ChatEvent.Done(List.of(), false));
        JsonNode request = new ObjectMapper().readTree(OLLAMA.requestsTo("/api/chat").getLast().body());
        assertThat(request.path("model").asText()).isEqualTo("qwen3:4b");
        assertThat(request.path("options").path("num_ctx").asInt()).isEqualTo(8192);
        // no think field: a thinking-only model such as qwen3:4b would otherwise write its reasoning into the answer
        assertThat(request.has("think")).as("think is not sent: %s", request).isFalse();
        assertThat(request.path("tools").size()).isEqualTo(4);
    }
}
