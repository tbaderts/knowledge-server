package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** The embedding settings of a {@code .env} file reach the kb-server container, and the example names them. */
class ComposeEmbeddingSettingsTest {

    @Test
    @SuppressWarnings("unchecked")
    void composePassesTheSettings() throws IOException {
        Map<String, Object> compose = new Yaml().load(Files.readString(Path.of("../docker-compose.yml")));
        Map<String, Object> services = (Map<String, Object>) compose.get("services");
        Map<String, Object> server = (Map<String, Object>) services.get("kb-server");
        assertThat((Map<String, Object>) server.get("environment"))
                .containsEntry("KNOWLEDGE_INDEX_EMBEDDINGS_ENABLED", "${EMBEDDINGS_ENABLED:-true}")
                .containsEntry("KNOWLEDGE_INDEX_EMBEDDINGS_PROVIDER", "${EMBEDDINGS_PROVIDER:-ollama}")
                .containsEntry("KNOWLEDGE_INDEX_EMBEDDINGS_MODEL", "${EMBEDDINGS_MODEL:-}")
                .containsEntry("KNOWLEDGE_INDEX_EMBEDDINGS_OPENROUTER_DATA_COLLECTION", "${OPENROUTER_DATA_COLLECTION:-deny}")
                .containsEntry("OPENROUTER_API_KEY", "${OPENROUTER_API_KEY:-}");
    }

    @Test
    void envExampleListsThem() throws IOException {
        assertThat(Files.readAllLines(Path.of("../.env.example")))
                .contains("#EMBEDDINGS_PROVIDER=ollama", "#EMBEDDINGS_MODEL=", "#OPENROUTER_API_KEY=",
                        "#OPENROUTER_DATA_COLLECTION=deny");
    }
}
