package io.kbserver.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The answer after a tool call streams: over HTTP, text arrives while the model still writes. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.main.web-application-type=reactive",
        "knowledge.chat.enabled=true",
        "knowledge.chat.provider=anthropic",
        "spring.ai.anthropic.api-key=test-key-123",
})
@ActiveProfiles({"test", "dev"})
class ChatStreamingAnthropicTest {

    private static final CountDownLatch TEXT_ARRIVED = new CountDownLatch(1);
    private static final AtomicBoolean ARRIVED_BEFORE_THE_END = new AtomicBoolean();

    /** The model writes its last piece only once the client has the first one, or gives up waiting. */
    static final StubHttpServer ANTHROPIC = AnthropicStub.toolCallThenText(
            "readKnowledgeBase", "{\"path\": \"sample/concepts/late-fees.md\"}",
            List.of("Late fees ", "accrue ", "daily."), ChatStreamingAnthropicTest::awaitText);

    private static void awaitText() {
        try {
            ARRIVED_BEFORE_THE_END.set(TEXT_ARRIVED.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @DynamicPropertySource
    static void anthropic(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.anthropic.base-url", ANTHROPIC::url);
    }

    @AfterAll
    static void stop() {
        ANTHROPIC.close();
    }

    @LocalServerPort
    int port;

    @Test
    void textReachesTheClientWhileTheModelStillWrites() {
        List<ServerSentEvent<String>> events = WebTestClient.bindToServer().baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(30)).build()
                .post().uri("/api/kb/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue("{\"messages\":[{\"role\":\"user\",\"content\":\"What are late fees?\"}]}")
                .exchange()
                .expectStatus().isOk()
                .returnResult(new ParameterizedTypeReference<ServerSentEvent<String>>() { }).getResponseBody()
                .doOnNext(e -> {
                    if ("text".equals(e.event())) {
                        TEXT_ARRIVED.countDown();
                    }
                })
                .collectList().block(Duration.ofSeconds(30));

        assertThat(events).extracting(ServerSentEvent::event).startsWith("tool", "text").endsWith("done");
        assertThat(ARRIVED_BEFORE_THE_END).as("the first text arrived before the last piece was sent").isTrue();
    }
}
