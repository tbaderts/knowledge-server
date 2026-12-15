package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** With provider anthropic and a key, chat runs on Claude through the same tool loop. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "knowledge.chat.enabled=true",
        "knowledge.chat.provider=anthropic",
        "spring.ai.anthropic.api-key=test-key-123",
})
@ActiveProfiles({"test", "dev"})
class ChatProviderAnthropicTest {

    static final StubHttpServer ANTHROPIC = AnthropicStub.toolCallThenText(
            "readKnowledgeBase", "{\"path\": \"sample/concepts/late-fees.md\"}", "Late fees accrue daily.");

    @DynamicPropertySource
    static void anthropic(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.anthropic.base-url", ANTHROPIC::url);
    }

    @AfterAll
    static void stop() {
        ANTHROPIC.close();
    }

    @Autowired
    ApplicationContext context;

    @Test
    void anthropicAnswersThroughTheToolLoop() throws Exception {
        assertThat(context.getBeansOfType(ChatModel.class).values())
                .singleElement().isInstanceOf(AnthropicChatModel.class);
        WebTestClient client = WebTestClient.bindToApplicationContext(context).build();

        client.get().uri("/api/kb/chat/status").exchange()
                .expectBody()
                .jsonPath("$.available").isEqualTo(true)
                .jsonPath("$.provider").isEqualTo("anthropic")
                .jsonPath("$.model").isEqualTo("claude-haiku-5-5");

        String stream = client.post().uri("/api/kb/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue("{\"messages\":[{\"role\":\"user\",\"content\":\"What are late fees?\"}]}")
                .exchange()
                .expectStatus().isOk()
                .returnResult(String.class).getResponseBody().collectList()
                .map(lines -> String.join("\n", lines)).block();
        assertThat(stream).contains("readKnowledgeBase").contains("Late fees accrue daily.");
        // the stream ends with done, whose sources name the document the tool read
        String last = stream.strip().lines().reduce((a, b) -> b).orElseThrow();
        JsonNode done = new ObjectMapper().readTree(last.startsWith("data:") ? last.substring(5) : last);
        assertThat(done.path("incomplete").asBoolean()).isFalse();
        assertThat(StreamSupport.stream(done.path("sources").spliterator(), false).map(JsonNode::asText))
                .containsExactly("sample/concepts/late-fees.md");

        List<StubHttpServer.Request> requests = ANTHROPIC.requestsTo("/v1/messages");
        assertThat(requests).hasSize(2);
        StubHttpServer.Request first = requests.getFirst();
        assertThat(first.header("x-api-key")).isEqualTo("test-key-123");
        JsonNode body = new ObjectMapper().readTree(first.body());
        assertThat(body.path("model").asText()).isEqualTo("claude-haiku-5-5");
        assertThat(StreamSupport.stream(body.path("tools").spliterator(), false).map(t -> t.path("name").asText()))
                .containsExactlyInAnyOrder("searchKnowledgeBase", "readKnowledgeBase", "getKnowledgeBaseOverview", "getRelatedKnowledge");
        // the second request carries the tool result: the document that was read
        assertThat(requests.get(1).body()).contains("tool_result").contains("late-fees.md");
    }
}
