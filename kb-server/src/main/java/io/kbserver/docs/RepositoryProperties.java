package io.kbserver.docs;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The knowledge repositories the server serves ({@code knowledge.repositories}). Each one has a
 * {@code name}, which is the prefix of every document path it serves ({@code <name>/<relative path>}),
 * and a {@code path} to its directory (absolute, or relative to the working directory).
 *
 * <p>Names are lowercase ({@code [a-z0-9][a-z0-9._-]*}) and unique; a violation is a configuration
 * error and fails startup. A directory that does not exist is not an error: the repository is
 * reported as unavailable (see {@link DocumentRepository}).
 *
 * <pre>
 * knowledge:
 *   repositories:
 *     - name: handbook
 *       path: ../handbook
 * </pre>
 *
 * Environment form: {@code KNOWLEDGE_REPOSITORIES_0_NAME}, {@code KNOWLEDGE_REPOSITORIES_0_PATH}, …
 */
@ConfigurationProperties("knowledge")
public record RepositoryProperties(List<Repo> repositories) {

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9._-]*");

    /** One configured repository. */
    public record Repo(String name, String path) {}

    public RepositoryProperties {
        // An entry with neither name nor path is an unset optional slot (e.g. KB_REPO2_* in compose): skip it
        repositories = repositories == null ? List.of() : repositories.stream()
                .filter(r -> !(isBlank(r.name()) && isBlank(r.path())))
                .toList();
        Set<String> seen = new HashSet<>();
        for (Repo repo : repositories) {
            if (repo.name() == null || !NAME.matcher(repo.name()).matches()) {
                throw new IllegalArgumentException("Invalid knowledge repository name '" + repo.name()
                        + "': use lowercase letters, digits, '.', '_' or '-', starting with a letter or digit");
            }
            if (repo.path() == null || repo.path().isBlank()) {
                throw new IllegalArgumentException("Knowledge repository '" + repo.name() + "' has no path");
            }
            if (!seen.add(repo.name())) {
                throw new IllegalArgumentException("Duplicate knowledge repository name '" + repo.name() + "'");
            }
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * Builds the configuration from {@code name=path} specs. A spec without a name ({@code path}
     * alone) is named after its directory, as a convenience for tests and tools.
     */
    public static RepositoryProperties of(String... specs) {
        List<Repo> repos = new ArrayList<>();
        for (String spec : specs) {
            int eq = spec.indexOf('=');
            if (eq > 0) {
                repos.add(new Repo(spec.substring(0, eq).trim(), spec.substring(eq + 1).trim()));
            } else {
                Path dir = Path.of(spec.trim()).toAbsolutePath().normalize();
                repos.add(new Repo(dir.getFileName().toString(), spec.trim()));
            }
        }
        return new RepositoryProperties(repos);
    }
}
