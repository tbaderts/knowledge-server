package io.kbserver.index;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RelationProperties;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.RetrievalEval.GoldenSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import org.springframework.context.ConfigurableApplicationContext;

/**
 * Retrieval quality evaluation against a knowledge repository.
 *
 * Runs the golden queries, and separately the everyday queries, and computes document-level recall@5
 * and MRR ({@link RetrievalEval}). By default only keyword search is measured, so CI needs no
 * embedding provider and no network. By default it uses the bundled sample repository
 * ({@code ../examples/sample-knowledge}, name {@code sample}) and
 * {@code retrieval-evals/golden-queries.yaml}. Any other repository and golden set can be evaluated
 * with the system properties {@code kb.eval.repository} ({@code name=dir}) and
 * {@code kb.eval.golden} (a file), passed through from Gradle {@code -P} properties.
 * {@code kb.eval.search-exclude} leaves folders of it out, as the server's {@code search-exclude}.
 *
 * With {@code kb.eval.embeddings} ({@code openrouter} or {@code ollama}; optionally
 * {@code kb.eval.embeddings.model}) semantic and hybrid search are measured too, through the
 * application's own wiring. That sends the repository's text to the provider.
 *
 * Every retrieval change (scoring, chunking, analyzers, fusion) must keep recall@5 and MRR of keyword
 * search on the golden queries at or above the floors. A golden file may set its own floors under
 * {@code baseline}; otherwise the defaults below apply. When retrieval improves, raise them; never
 * lower them silently. The other figures are reported without floors.
 */
@Tag("eval")
class RetrievalEvalTest {

    /** Default floors for the sample set: the values measured 2026-11-28 (keyword search, 13 queries),
     *  rounded down to one decimal: recall@5 = 1.000, MRR = 0.885. A 14th query (relatedTo), added
     *  2026-12-30, makes it 0.893 without a change of the search. */
    private static final double DEFAULT_RECALL_AT_5 = 1.0;
    private static final double DEFAULT_MRR = 0.8;

    private static final String REPOSITORY = System.getProperty(
            "kb.eval.repository", "sample=../examples/sample-knowledge");
    private static final String GOLDEN_FILE = System.getProperty("kb.eval.golden");
    private static final String SEARCH_EXCLUDE = System.getProperty("kb.eval.search-exclude", "");
    /** An embedding provider, or null for keyword search only. */
    private static final String PROVIDER = System.getProperty("kb.eval.embeddings");
    private static final String MODEL = System.getProperty("kb.eval.embeddings.model", "");

    private static String repositoryName;
    private static Path repositoryPath;
    private static GoldenSet golden;

    @BeforeAll
    static void loadGoldenQueries() throws IOException {
        int eq = REPOSITORY.indexOf('=');
        repositoryName = REPOSITORY.substring(0, eq);
        repositoryPath = Path.of(REPOSITORY.substring(eq + 1)).toAbsolutePath().normalize();
        assumeTrue(Files.isDirectory(repositoryPath),
                "knowledge repository not found at " + repositoryPath + " — skipping eval");
        golden = loadGoldenSet();
    }

    @Test
    void recallAt5AndMrrMeetBaseline() {
        assumeTrue(!golden.queries().isEmpty(), "no golden queries found");

        RetrievalEval.Report report = PROVIDER == null ? keywordOnly() : withProvider();

        // Not logged: the application of a provider run logs to its file only
        System.out.printf("=== Retrieval eval (document level) — repository %s ===%n%s", repositoryName, report.text());
        report.requireFloors(golden.floor("recallAt5", DEFAULT_RECALL_AT_5), golden.floor("mrr", DEFAULT_MRR));
    }

    private static RepositoryProperties.Repo repository() {
        return new RepositoryProperties.Repo(repositoryName, repositoryPath.toString(), List.of(SEARCH_EXCLUDE.split(",")));
    }

    private static RetrievalEval.Report keywordOnly() {
        DocumentRepository documents = new DocumentRepository(new RepositoryProperties(List.of(repository())), new MarkdownParser());
        KnowledgeIndexProperties properties = IndexTestSupport.bm25OnlyProperties();
        // The same relation keys as the application of a provider run
        ConceptRelations relations = new ConceptRelations(documents, new RelationProperties(
                List.of(System.getenv().getOrDefault("KNOWLEDGE_RELATIONS_KEYS", "").split(","))));
        KnowledgeIndexService index = IndexTestSupport.buildIndex(documents, properties,
                IndexTestSupport.disabledEmbeddings(properties), relations);
        return RetrievalEval.run(index, relations, golden);
    }

    private static RetrievalEval.Report withProvider() {
        try (ConfigurableApplicationContext application = RetrievalEval.application(
                REPOSITORY, SEARCH_EXCLUDE, PROVIDER, MODEL, Path.of("build/eval-index"))) {
            return RetrievalEval.run(application, golden);
        }
    }

    /** Every expected document of the golden set exists, so a moved or deleted page cannot hide a miss. */
    @Test
    void expectedPathsExist() {
        List<String> missing = Stream.concat(golden.queries().stream(), golden.everyday().stream())
                .flatMap(q -> q.expected().stream())
                .distinct()
                .filter(p -> !p.startsWith(repositoryName + "/")
                        || !Files.isRegularFile(repositoryPath.resolve(p.substring(repositoryName.length() + 1))))
                .toList();
        assertTrue(missing.isEmpty(), "golden set expects documents that do not exist: " + missing);
    }

    /** At least one golden query per top-level folder of the repository (minus `excludeFolders` and the folders left out of search). */
    @Test
    void goldenSetCoversEveryTopLevelFolder() throws IOException {
        Set<String> sections;
        try (Stream<Path> dirs = Files.list(repositoryPath)) {
            sections = dirs.filter(Files::isDirectory)
                    .map(d -> d.getFileName().toString())
                    .filter(name -> !golden.excludeFolders().contains(name))
                    .filter(name -> !repository().searchExclude().contains(name))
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

    private static GoldenSet loadGoldenSet() throws IOException {
        try (InputStream in = GOLDEN_FILE != null ? Files.newInputStream(Path.of(GOLDEN_FILE))
                : RetrievalEvalTest.class.getResourceAsStream("/retrieval-evals/golden-queries.yaml")) {
            return GoldenSet.load(in);
        }
    }
}
