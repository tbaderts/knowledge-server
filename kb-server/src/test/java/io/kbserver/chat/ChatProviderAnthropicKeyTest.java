package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The API key shows up nowhere: not in the status, the error event, a Problem+JSON body or the log. */
@SpringBootTest(properties = {
        "spring.main.web-application-type=reactive",
        "knowledge.chat.enabled=true",
        "knowledge.chat.provider=anthropic",
        "spring.ai.anthropic.api-key=sk-ant-secret-key-987",
        "spring.ai.anthropic.max-retries=0",
})
@ActiveProfiles({"test", "dev"})
@ExtendWith(OutputCaptureExtension.class)
class ChatProviderAnthropicKeyTest {

    static final String KEY = "sk-ant-secret-key-987";
    static final StubHttpServer ANTHROPIC = AnthropicStub.rejectingTheKey();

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
    void keyNeverLeaks(CapturedOutput output) {
        WebTestClient client = WebTestClient.bindToApplicationContext(context).build();

        String status = client.get().uri("/api/kb/chat/status").exchange()
                .expectStatus().isOk().expectBody(String.class).returnResult().getResponseBody();

        String stream = client.post().uri("/api/kb/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue("{\"messages\":[{\"role\":\"user\",\"content\":\"q\"}]}")
                .exchange()
                .returnResult(String.class).getResponseBody().collectList()
                .map(lines -> String.join("\n", lines)).block();

        String problem = client.post().uri("/api/kb/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"messages\":[]}")
                .exchange()
                .expectStatus().isBadRequest().expectBody(String.class).returnResult().getResponseBody();

        assertThat(ANTHROPIC.requests).isNotEmpty();                // the provider really rejected the key
        assertThat(stream).contains("[redacted]");                   // and its message reached the user, without it
        assertThat(output.getAll()).contains("[Chat] the answer failed");  // the log was captured: the check below is real
        for (String text : List.of(status, stream, problem, output.getAll())) {
            assertThat(text).doesNotContain(KEY);
        }
    }
}
