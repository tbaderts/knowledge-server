package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** The folders to leave out of search reach the kb-server container, and the example names them. */
class ComposeRepositorySettingsTest {

    @Test
    @SuppressWarnings("unchecked")
    void composePassesTheFoldersToLeaveOut() throws IOException {
        Map<String, Object> compose = new Yaml().load(Files.readString(Path.of("../docker-compose.yml")));
        Map<String, Object> services = (Map<String, Object>) compose.get("services");
        Map<String, Object> server = (Map<String, Object>) services.get("kb-server");
        assertThat((Map<String, Object>) server.get("environment"))
                .containsEntry("KNOWLEDGE_REPOSITORIES_0_SEARCHEXCLUDE", "${KB_REPO_SEARCH_EXCLUDE:-}")
                .containsEntry("KNOWLEDGE_REPOSITORIES_1_SEARCHEXCLUDE", "${KB_REPO2_SEARCH_EXCLUDE:-}");
    }

    @Test
    void envExampleListsThem() throws IOException {
        assertThat(Files.readAllLines(Path.of("../.env.example")))
                .contains("#KB_REPO_SEARCH_EXCLUDE=drafts,archive/old", "#KB_REPO2_SEARCH_EXCLUDE=");
    }
}
