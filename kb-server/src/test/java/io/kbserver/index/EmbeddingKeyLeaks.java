package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.kbserver.kb.KnowledgeBaseTools;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Looks for the API key wherever a user can read: the log, the MCP answers and the REST responses. */
final class EmbeddingKeyLeaks {

    private EmbeddingKeyLeaks() {
    }

    static void assertNone(String key, CapturedOutput output, KnowledgeBaseTools tools, WebTestClient client) {
        List<String> texts = List.of(
                tools.searchKnowledgeBase("late fees", 5, null, null, null, null),
                tools.getKnowledgeBaseOverview(null, null, null, null),
                get(client, "/api/kb/search/hybrid?query=late fees"),
                get(client, "/api/kb/search/semantic?query=late fees"),
                get(client, "/api/kb/health"),
                output.getAll());
        assertThat(output.getAll()).as("the log was captured").contains("[Index]");
        assertThat(texts).allSatisfy(text -> assertThat(text).isNotBlank().doesNotContain(key));
    }

    private static String get(WebTestClient client, String uri) {
        return client.get().uri(uri).exchange().expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
    }
}
