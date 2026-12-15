package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.reactive.server.WebTestClient;

/** An unknown provider: the server starts, no chat model is built, and the status names the choices. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "knowledge.chat.enabled=true",
        "knowledge.chat.provider=openai",
        "spring.ai.anthropic.api-key=sk-unused",
})
@ActiveProfiles({"test", "dev"})
class ChatProviderUnknownTest {

    @Autowired
    ApplicationContext context;

    @Test
    void unknownProviderIsUnavailable() {
        assertThat(context.getBeansOfType(ChatModel.class)).isEmpty();
        WebTestClient.bindToApplicationContext(context).build()
                .get().uri("/api/kb/chat/status").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.available").isEqualTo(false)
                .jsonPath("$.provider").isEqualTo("openai")
                .jsonPath("$.reason").isEqualTo("Unknown chat provider 'openai': use ollama or anthropic.");
    }
}
