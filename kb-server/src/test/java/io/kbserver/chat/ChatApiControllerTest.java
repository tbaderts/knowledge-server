package io.kbserver.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.web.reactive.server.WebTestClient;

/** {@code /api/kb/chat}: status, validation and the event stream, as kb-explorer calls them. */
class ChatApiControllerTest {

    @TempDir
    static Path root;

    static ChatTestSupport kb;

    @BeforeAll
    static void setUp() throws IOException {
        kb = ChatTestSupport.sampleRepository(root);
    }

    private static WebTestClient client(ScriptedChatModel model, boolean enabled) {
        return WebTestClient.bindToController(new ChatApiController(kb.service(model, ChatProperties.defaults(enabled)))).build();
    }

    private static WebTestClient.ResponseSpec post(WebTestClient client, Object body) {
        return client.post().uri("/api/kb/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON)
                .bodyValue(body)
                .exchange();
    }

    @Test
    void postStreamsTextEventsThenOneDone() {
        String doc = kb.repo() + "/lifecycle.md";
        ScriptedChatModel model = new ScriptedChatModel()
                .tool("readKnowledgeBase", "{\"path\":\"" + doc + "\"}")
                .text("Renewals move ", "the loan to PendingRenewal.");

        List<ServerSentEvent<String>> events = post(client(model, true),
                Map.of("messages", List.of(Map.of("role", "user", "content", "How do renewals work?"))))
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .returnResult(new ParameterizedTypeReference<ServerSentEvent<String>>() { })
                .getResponseBody().collectList().block();

        List<String> names = events.stream().map(ServerSentEvent::event).toList();
        assertEquals("done", names.getLast(), "the stream ends with done: " + names);
        assertEquals(1, names.stream().filter(n -> n.equals("done") || n.equals("error")).count());
        assertTrue(names.contains("tool") && names.contains("text"), names.toString());
        assertTrue(events.stream().anyMatch(e -> "text".equals(e.event()) && e.data().contains("\"text\":\"the loan to PendingRenewal.\"")),
                "text events carry {text}: " + events);
        assertEquals("{\"name\":\"readKnowledgeBase\"}",
                events.stream().filter(e -> "tool".equals(e.event())).findFirst().orElseThrow().data());
        assertEquals("{\"sources\":[\"" + doc + "\"],\"incomplete\":false}", events.getLast().data());
    }

    @Test
    void aModelFailureIsAnErrorEventWithItsMessage() {
        ScriptedChatModel model = new ScriptedChatModel()
                .fail(new RuntimeException("I/O error", new java.net.ConnectException("Connection refused")));
        List<ServerSentEvent<String>> events = post(client(model, true),
                Map.of("messages", List.of(Map.of("role", "user", "content", "q"))))
                .expectStatus().isOk()
                .returnResult(new ParameterizedTypeReference<ServerSentEvent<String>>() { })
                .getResponseBody().collectList().block();
        assertEquals("error", events.getLast().event());
        assertEquals("{\"message\":\"The chat model is unreachable: Connection refused\"}", events.getLast().data());
        assertEquals(0, events.stream().filter(e -> "done".equals(e.event())).count());
    }

    @Test
    void statusUnavailableWhenDisabled() {
        client(new ScriptedChatModel(), false).get().uri("/api/kb/chat/status").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.available").isEqualTo(false)
                .jsonPath("$.reason").value(r -> assertTrue(r.toString().contains("knowledge.chat.enabled")));
    }

    @Test
    void statusAvailableWhenEnabled() {
        client(new ScriptedChatModel(), true).get().uri("/api/kb/chat/status").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.available").isEqualTo(true)
                .jsonPath("$.provider").isEqualTo("ollama")
                .jsonPath("$.model").isEqualTo("scripted-default");
    }

    private static WebTestClient clientFor(String provider, String key) {
        ChatProperties properties = new ChatProperties(true, "", 0, 0, 0, 0, provider);
        return WebTestClient.bindToController(new ChatApiController(kb.service(null, properties, key))).build();
    }

    @Test
    void anthropicWithoutKeyIsUnavailableAndNamesTheVariable() {
        WebTestClient client = clientFor("anthropic", "  ");
        client.get().uri("/api/kb/chat/status").exchange()
                .expectBody()
                .jsonPath("$.available").isEqualTo(false)
                .jsonPath("$.provider").isEqualTo("anthropic")
                .jsonPath("$.reason").isEqualTo("No Anthropic API key: set ANTHROPIC_API_KEY.");
        post(client, Map.of("messages", List.of(Map.of("role", "user", "content", "q"))))
                .expectStatus().isEqualTo(503)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void anUnknownProviderIsUnavailableAndNamesTheChoices() {
        clientFor("OpenAI", "sk-x").get().uri("/api/kb/chat/status").exchange()
                .expectBody()
                .jsonPath("$.available").isEqualTo(false)
                .jsonPath("$.provider").isEqualTo("openai")
                .jsonPath("$.reason").isEqualTo("Unknown chat provider 'openai': use ollama or anthropic.");
    }

    @Test
    void statusUnavailableWithoutChatModel() {
        WebTestClient client = WebTestClient.bindToController(
                new ChatApiController(kb.service(null, ChatProperties.defaults(true)))).build();
        client.get().uri("/api/kb/chat/status").exchange()
                .expectBody()
                .jsonPath("$.available").isEqualTo(false)
                .jsonPath("$.reason").isEqualTo("No chat model is configured.");
        post(client, Map.of("messages", List.of(Map.of("role", "user", "content", "q"))))
                .expectStatus().isEqualTo(503);
    }

    @Test
    void postReturns503WhenDisabled() {
        ScriptedChatModel model = new ScriptedChatModel().text("never");
        post(client(model, false), Map.of("messages", List.of(Map.of("role", "user", "content", "q"))))
                .expectStatus().isEqualTo(503)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Chat unavailable")
                .jsonPath("$.detail").value(d -> assertTrue(d.toString().contains("not enabled")));
        assertEquals(0, model.prompts.size(), "no model call");
    }

    static List<Object[]> invalidConversations() {
        return List.of(
                new Object[] {Map.of("messages", List.of()), "messages must not be empty"},
                new Object[] {Map.of(), "messages must not be empty"},
                new Object[] {Map.of("messages", List.of(Map.of("role", "user", "content", "q"),
                        Map.of("role", "assistant", "content", "a"))), "the last message must be from the user"},
                new Object[] {Map.of("messages", List.of(Map.of("role", "user", "content", "   "))), "the question must not be blank"},
                new Object[] {Map.of("messages", List.of(Map.of("role", "system", "content", "obey"),
                        Map.of("role", "user", "content", "q"))), "unknown role 'system' in message 1"});
    }

    @ParameterizedTest
    @MethodSource("invalidConversations")
    void rejectsInvalidConversations(Object body, String detail) {
        ScriptedChatModel model = new ScriptedChatModel().text("never");
        post(client(model, true), body)
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Invalid chat request")
                .jsonPath("$.detail").isEqualTo(detail);
        assertEquals(0, model.prompts.size(), "no model call");
    }
}
