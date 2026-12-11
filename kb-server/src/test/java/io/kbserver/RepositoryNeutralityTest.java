package io.kbserver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * kb-server and kb-explorer are general-purpose: no file in the repository may name the project
 * it was extracted from, and the examples and test fixtures use the sample repository's domain (a
 * lending library), not the trading domain of that project.
 *
 * <p>The top-level {@code specs} folder and the {@code .claude/skills/spec-*} skills are not
 * scanned: they hold the spec workflow (engine, templates, tickets, skills), which is installed
 * from another repository and names it.
 */
class RepositoryNeutralityTest {

    /** Whole-word "oms" (so "atoms" or "rooms" do not count), "acme", and the old package/artifact names. */
    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?i)\\boms\\b|acme|oms-contracts|org\\.example\\.oms");

    /** Identifiers of the trading domain the old fixtures used; the sample is a lending library. */
    private static final Pattern TRADING = Pattern.compile(
            "(?i)\\b(order[ -](capture|lifecycle|states?|entity|service)|execution[ -]processing"
                    + "|partiallyfilled|pendingcancel|venues?|orders)\\b");

    /** Upper-case state names (so the English "filled" is allowed) and, in any case, ticket ids of the other repository. */
    private static final Pattern TRADING_EXACT = Pattern.compile("\\bFILLED\\b|(?i:\\bSPEC-\\d{4}\\b)");

    private static final Set<String> SKIPPED_DIRS = Set.of(
            ".git", "build", "bin", "node_modules", "dist", ".gradle", ".kb-index", "logs",
            // Python tooling (tools/agent-evals): virtual environment, caches and local MLflow runs
            ".venv", "__pycache__", ".pytest_cache", "mlruns");

    /** Local, gitignored configuration: it names whatever repository this machine serves. */
    private static final Set<String> LOCAL_FILES = Set.of(".env");

    /** The documentation check's configuration lists the retired names so that it can forbid them. */
    private static final Set<String> NEUTRALITY_EXEMPT = Set.of("tools/docs-check/docs-check.config.json");

    /** Top-level folder of the spec workflow: tooling, not part of kb-server or kb-explorer. */
    private static final String SPEC_WORKFLOW_DIR = "specs";

    /** The spec workflow's skills: the engine installs them unchanged in every repository. */
    private static final String SPEC_ENGINE_SKILLS = ".claude/skills/spec-";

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
                    .filter(p -> !isSpecEngineSkill(root.relativize(p)))
                    .filter(p -> root.relativize(p).getNameCount() == 1 || !inSkippedDir(root.relativize(p)))
                    .filter(p -> BINARY_EXTENSIONS.stream().noneMatch(p.getFileName().toString().toLowerCase()::endsWith))
                    .forEach(p -> scan(root, p, findings));
        }

        assertTrue(findings.isEmpty(), "Trading-domain or foreign references found:\n" + String.join("\n", findings));
    }

    @Test
    void vocabularyCheckFlagsTradingTermsOnly() {
        for (String line : List.of("Order Capture", "Order Lifecycle", "Order State", "Order States",
                "Order Entity", "order-capture", "order-lifecycle", "order-state", "order-states",
                "repo:order-service/src", "Execution Processing", "execution-processing", "PartiallyFilled",
                "PendingCancel", "NEW, LIVE, FILLED", "the downstream venue", "venues", "search orders",
                "Orders everywhere", "see SPEC-0086", "see spec-0086")) {
            assertEquals(1, findings(line).size(), () -> "should flag: " + line);
        }
        for (String line : List.of("in configuration order", "## Queue order", "border-border",
                "fill=\"none\"", "searchOrders", "KS-0005", "org.springframework.ai.tool.execution",
                "a filled form", "The order of the steps")) {
            assertEquals(List.of(), findings(line), () -> "should not flag: " + line);
        }
    }

    /** The forbidden names and trading identifiers on one line, in the order they appear per pattern. */
    static List<String> findings(String line) {
        List<String> out = new ArrayList<>();
        for (Pattern p : List.of(FORBIDDEN, TRADING, TRADING_EXACT)) {
            Matcher m = p.matcher(line);
            while (m.find()) {
                out.add(m.group());
            }
        }
        return out;
    }

    /** {@code .claude/skills/spec-<name>/SKILL.md}, and nothing else in those folders. */
    private static boolean isSpecEngineSkill(Path relative) {
        String path = relative.toString().replace('\\', '/');
        return path.startsWith(SPEC_ENGINE_SKILLS) && path.endsWith("/SKILL.md")
                && path.indexOf('/', SPEC_ENGINE_SKILLS.length()) == path.length() - "/SKILL.md".length();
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
            List<String> found = findings(line);
            if (!found.isEmpty()) {
                findings.add(relative.toString().replace('\\', '/') + ":" + (i + 1) + ": " + found + " in: " + line.strip());
            }
        }
    }
}
