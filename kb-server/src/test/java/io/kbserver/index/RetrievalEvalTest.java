package io.kbserver.index;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.kbserver.index.KnowledgeIndexService.SearchHit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import lombok.extern.slf4j.Slf4j;

/**
 * Retrieval quality evaluation against a knowledge repository.
 *
 * Runs the golden queries through the BM25 retriever (embeddings disabled so CI needs no Ollama) and
 * computes document-level recall@5 and MRR. By default it uses the bundled sample repository
 * ({@code ../examples/sample-knowledge}, name {@code sample}) and
 * {@code retrieval-evals/golden-queries.yaml}. Any other repository and golden set can be evaluated
 * with the system properties {@code kb.eval.repository} ({@code name=dir}) and
 * {@code kb.eval.golden} (a file), passed through from Gradle {@code -P} properties.
 *
 * Every retrieval change (scoring, chunking, analyzers, fusion) must keep recall@5 and MRR at or
 * above the floors. A golden file may set its own floors under {@code baseline}; otherwise the
 * defaults below apply. When retrieval improves, raise them; never lower them silently.
 */
@Slf4j
@Tag("eval")
class RetrievalEvalTest {

    /** Default floors for the sample set. Measured 2026-11-28 (BM25-only, 13 queries, 11 concepts):
     *  recall@5 = 1.000, MRR = 0.885; floors are the measured values rounded down to one decimal. */
    private static final double DEFAULT_RECALL_AT_5 = 1.0;
    private static final double DEFAULT_MRR = 0.8;

    private static final String REPOSITORY = System.getProperty(
            "kb.eval.repository", "sample=../examples/sample-knowledge");
    private static final String GOLDEN_FILE = System.getProperty("kb.eval.golden");

    private static String repositoryName;
    private static Path repositoryPath;
    private static GoldenSet golden;
    private static KnowledgeIndexService index;

    record GoldenQuery(String query, List<String> expected) {}

    record GoldenSet(List<GoldenQuery> queries, double recallFloor, double mrrFloor, Set<String> excludeFolders) {}

    @BeforeAll
    static void buildIndex() throws IOException {
        int eq = REPOSITORY.indexOf('=');
        repositoryName = REPOSITORY.substring(0, eq);
        repositoryPath = Path.of(REPOSITORY.substring(eq + 1)).toAbsolutePath().normalize();
        assumeTrue(Files.isDirectory(repositoryPath),
                "knowledge repository not found at " + repositoryPath + " — skipping eval");
        golden = loadGoldenSet();
        index = IndexTestSupport.buildIndex(REPOSITORY);
    }

    @Test
    void recallAt5AndMrrMeetBaseline() {
        assumeTrue(!golden.queries().isEmpty(), "no golden queries found");

        int recalled = 0;
        double reciprocalRankSum = 0;
        List<String> misses = new ArrayList<>();

        for (GoldenQuery gq : golden.queries()) {
            // Rank distinct documents by their best section hit
            var response = index.search(gq.query(), 20, null, null);
            Set<String> rankedDocs = new LinkedHashSet<>();
            for (SearchHit hit : response.hits()) {
                rankedDocs.add(hit.path());
            }

            int rank = 0;
            int found = 0;
            for (String doc : rankedDocs) {
                rank++;
                if (rank > 5) break;
                if (gq.expected().contains(doc)) {
                    found = rank;
                    break;
                }
            }
            log.debug("RANK {} for \"{}\" top: {}", found, gq.query(), rankedDocs.stream().limit(3).toList());
            if (found > 0) {
                recalled++;
                reciprocalRankSum += 1.0 / found;
            } else {
                misses.add(gq.query() + "  -> got: " + rankedDocs.stream().limit(5).toList());
            }
        }

        double recallAt5 = (double) recalled / golden.queries().size();
        double mrr = reciprocalRankSum / golden.queries().size();

        log.info("=== Retrieval eval (BM25-only, doc-level) — repository {} ===", repositoryName);
        log.info("Queries: {}   recall@5: {}   MRR: {}   (floors {} / {})",
                golden.queries().size(), "%.3f".formatted(recallAt5), "%.3f".formatted(mrr),
                golden.recallFloor(), golden.mrrFloor());
        misses.forEach(m -> log.info("MISS: {}", m));

        assertTrue(recallAt5 >= golden.recallFloor(),
                "recall@5 regression: %.3f < baseline %.2f. Misses:%n%s"
                        .formatted(recallAt5, golden.recallFloor(), String.join("\n", misses)));
        assertTrue(mrr >= golden.mrrFloor(),
                "MRR regression: %.3f < baseline %.2f".formatted(mrr, golden.mrrFloor()));
    }

    /** Every expected document of the golden set exists, so a moved or deleted page cannot hide a miss. */
    @Test
    void expectedPathsExist() {
        List<String> missing = golden.queries().stream()
                .flatMap(q -> q.expected().stream())
                .distinct()
                .filter(p -> !p.startsWith(repositoryName + "/")
                        || !Files.isRegularFile(repositoryPath.resolve(p.substring(repositoryName.length() + 1))))
                .toList();
        assertTrue(missing.isEmpty(), "golden set expects documents that do not exist: " + missing);
    }

    /** At least one golden query per top-level folder of the repository (minus `excludeFolders`). */
    @Test
    void goldenSetCoversEveryTopLevelFolder() throws IOException {
        Set<String> sections;
        try (Stream<Path> dirs = Files.list(repositoryPath)) {
            sections = dirs.filter(Files::isDirectory)
                    .map(d -> d.getFileName().toString())
                    .filter(name -> !golden.excludeFolders().contains(name))
                    .filter(name -> !name.startsWith("."))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
        Set<String> covered = golden.queries().stream()
                .flatMap(q -> q.expected().stream())
                .map(p -> p.split("/"))
                .filter(parts -> parts.length > 2)
                .map(parts -> parts[1])
                .collect(Collectors.toSet());
        Set<String> uncovered = new TreeSet<>(sections);
        uncovered.removeAll(covered);
        assertTrue(uncovered.isEmpty(), "sections without a golden query: " + uncovered);
    }

    @SuppressWarnings("unchecked")
    private static GoldenSet loadGoldenSet() throws IOException {
        Map<String, Object> root;
        if (GOLDEN_FILE != null) {
            try (InputStream in = Files.newInputStream(Path.of(GOLDEN_FILE))) {
                root = new Yaml().load(in);
            }
        } else {
            try (InputStream in = RetrievalEvalTest.class.getResourceAsStream("/retrieval-evals/golden-queries.yaml")) {
                root = in == null ? Map.of() : new Yaml().load(in);
            }
        }
        List<Map<String, Object>> queries = (List<Map<String, Object>>) root.getOrDefault("queries", List.of());
        Map<String, Object> baseline = (Map<String, Object>) root.getOrDefault("baseline", Map.of());
        List<String> exclude = (List<String>) root.getOrDefault("excludeFolders", List.of());
        return new GoldenSet(
                queries.stream()
                        .map(q -> new GoldenQuery((String) q.get("query"), (List<String>) q.get("expected")))
                        .toList(),
                ((Number) baseline.getOrDefault("recallAt5", DEFAULT_RECALL_AT_5)).doubleValue(),
                ((Number) baseline.getOrDefault("mrr", DEFAULT_MRR)).doubleValue(),
                Set.copyOf(exclude));
    }
}
