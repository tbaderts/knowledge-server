package io.kbserver.docs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import io.kbserver.docs.RepositoryProperties.Repo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/** The {@code search-exclude} setting of a repository: folders relative to its root. */
class RepositoryPropertiesTest {

    private static List<String> excluded(String... folders) {
        return new RepositoryProperties(List.of(new Repo("library", "/tmp/library", Arrays.asList(folders))))
                .repositories().getFirst().searchExclude();
    }

    /** As the server reads it, from environment variables. */
    private static RepositoryProperties fromEnvironment(Map<String, Object> variables) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME + "-test-systemEnvironment", variables));
        return Binder.get(environment).bind("knowledge", RepositoryProperties.class).get();
    }

    @Test
    void foldersAreNormalised() {
        assertThat(excluded("drafts", " archive/old/ ", "./notes", "a\\b", "", " ", null, "drafts/"))
                .containsExactly("drafts", "archive/old", "notes", "a/b");
        assertThat(excluded()).isEmpty();
        assertThat(new RepositoryProperties(List.of(new Repo("library", "/tmp/library", null)))
                .repositories().getFirst().searchExclude()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/etc", "..", "../other", "drafts/../..", "a/../b", ".", "./", "C:\\drafts", "\\\\host\\share"})
    void aFolderOutsideTheRepositoryIsRefused(String folder) {
        assertThatThrownBy(() -> excluded("drafts", folder))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("search-exclude").hasMessageContaining("'library'").hasMessageContaining(folder);
    }

    @Test
    void theEnvironmentSetsACommaSeparatedList() {
        Map<String, Object> variables = Map.of(
                "KNOWLEDGE_REPOSITORIES_0_NAME", "library",
                "KNOWLEDGE_REPOSITORIES_0_PATH", "/tmp/library",
                "KNOWLEDGE_REPOSITORIES_0_SEARCHEXCLUDE", "drafts,archive/old",
                // Docker Compose passes an unset second slot as empty values
                "KNOWLEDGE_REPOSITORIES_1_NAME", "",
                "KNOWLEDGE_REPOSITORIES_1_PATH", "",
                "KNOWLEDGE_REPOSITORIES_1_SEARCHEXCLUDE", "");

        assertThat(fromEnvironment(variables).repositories()).singleElement()
                .satisfies(repo -> assertThat(repo.searchExclude()).containsExactly("drafts", "archive/old"));
    }

    @Test
    void anInvalidFolderInTheEnvironmentStopsTheBinding() {
        assertThatThrownBy(() -> fromEnvironment(Map.of(
                "KNOWLEDGE_REPOSITORIES_0_NAME", "library",
                "KNOWLEDGE_REPOSITORIES_0_PATH", "/tmp/library",
                "KNOWLEDGE_REPOSITORIES_0_SEARCHEXCLUDE", "../secret")))
                .isInstanceOf(BindException.class).rootCause().hasMessageContaining("search-exclude");
    }

    /** A list comes whole from one source: name and path in a file are not combined with this variable. */
    @Test
    void foldersWithoutARepositoryStopTheBinding() {
        assertThatThrownBy(() -> fromEnvironment(Map.of("KNOWLEDGE_REPOSITORIES_0_SEARCHEXCLUDE", "drafts")))
                .isInstanceOf(BindException.class).rootCause()
                .hasMessageContaining("search-exclude").hasMessageContaining("name and path");
    }
}
