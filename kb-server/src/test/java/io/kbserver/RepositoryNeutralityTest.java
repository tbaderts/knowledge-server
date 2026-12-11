package io.kbserver;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * kb-server and kb-explorer are general-purpose: no file in the repository may name the project
 * it was extracted from.
 *
 * <p>The top-level {@code specs} folder is not scanned: it holds the spec workflow (engine,
 * templates, tickets), which is installed from another repository and names it.
 */
class RepositoryNeutralityTest {

    /** Whole-word "oms" (so "atoms" or "rooms" do not count), "acme", and the old package/artifact names. */
    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?i)\\boms\\b|acme|oms-contracts|org\\.example\\.oms");

    private static final Set<String> SKIPPED_DIRS = Set.of(
            ".git", "build", "bin", "node_modules", "dist", ".gradle", ".kb-index", "logs");

    /** Local, gitignored configuration: it names whatever repository this machine serves. */
    private static final Set<String> LOCAL_FILES = Set.of(".env");

    /** The documentation check's configuration lists the retired names so that it can forbid them. */
    private static final Set<String> NEUTRALITY_EXEMPT = Set.of("tools/docs-check/docs-check.config.json");

    /** Top-level folder of the spec workflow: tooling, not part of kb-server or kb-explorer. */
    private static final String SPEC_WORKFLOW_DIR = "specs";

    private static final Set<String> BINARY_EXTENSIONS = Set.of(
            ".jar", ".png", ".jpg", ".jpeg", ".gif", ".ico", ".woff", ".woff2");

    @Test
    void noOmsReferencesInRepository() throws IOException {
        Path root = Path.of("..").toAbsolutePath().normalize();
        Path self = Path.of("src/test/java/io/kbserver/RepositoryNeutralityTest.java").toAbsolutePath().normalize();
        List<String> findings = new ArrayList<>();

        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile)
                    .filter(p -> !p.equals(self))
                    .filter(p -> !LOCAL_FILES.contains(root.relativize(p).toString()))
                    .filter(p -> !NEUTRALITY_EXEMPT.contains(root.relativize(p).toString().replace('\\', '/')))
                    .filter(p -> !root.relativize(p).startsWith(SPEC_WORKFLOW_DIR))
                    .filter(p -> root.relativize(p).getNameCount() == 1 || !inSkippedDir(root.relativize(p)))
                    .filter(p -> BINARY_EXTENSIONS.stream().noneMatch(p.getFileName().toString().toLowerCase()::endsWith))
                    .forEach(p -> scan(root, p, findings));
        }

        assertTrue(findings.isEmpty(), "OMS references found:\n" + String.join("\n", findings));
    }

    private static boolean inSkippedDir(Path relative) {
        for (int i = 0; i < relative.getNameCount() - 1; i++) {
            if (SKIPPED_DIRS.contains(relative.getName(i).toString())) {
                return true;
            }
        }
        return false;
    }

    private static void scan(Path root, Path file, List<String> findings) {
        Path relative = root.relativize(file);
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (MalformedInputException e) {
            return; // not UTF-8 text
        } catch (IOException e) {
            findings.add(relative + ": unreadable (" + e.getMessage() + ")");
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (FORBIDDEN.matcher(line).find()) {
                findings.add(relative.toString().replace('\\', '/') + ":" + (i + 1) + ": " + line.strip());
            }
        }
    }
}
