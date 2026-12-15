package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.reactive.server.WebTestClient;

import io.kbserver.kb.KnowledgeBaseTools;

/** Anthropic chosen without a key: the server starts and serves everything but chat, and says why. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "knowledge.chat.enabled=true",
        "knowledge.chat.provider=anthropic",
        "spring.ai.anthropic.api-key=",
})
@ActiveProfiles({"test", "dev"})
class ChatProviderMissingKeyTest {

    @Autowired
    ApplicationContext context;

    @Autowired
    KnowledgeBaseTools tools;

    @Test
    void startsWithoutKeyAndReportsIt() {
        assertThat(context.getBeansOfType(ChatModel.class)).isEmpty();
        assertThat(context.getBean(ApiKeyLogGuard.class).active()).isFalse();
        assertThat(tools.readKnowledgeBase("sample/concepts/late-fees.md", null, null, null)).contains("Late");

        WebTestClient client = WebTestClient.bindToApplicationContext(context).build();
        client.get().uri("/api/kb/repositories").exchange().expectStatus().isOk();
        client.get().uri("/api/kb/chat/status").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.available").isEqualTo(false)
                .jsonPath("$.provider").isEqualTo("anthropic")
                .jsonPath("$.reason").isEqualTo("No Anthropic API key: set ANTHROPIC_API_KEY.");
        client.post().uri("/api/kb/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"messages\":[{\"role\":\"user\",\"content\":\"q\"}]}")
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.detail").isEqualTo("No Anthropic API key: set ANTHROPIC_API_KEY.");
    }
}
