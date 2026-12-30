package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import io.kbserver.chat.StubHttpServer;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.KnowledgeIndexService.SearchMode;
import io.kbserver.index.RetrievalEval.Figure;
import io.kbserver.index.RetrievalEval.GoldenSet;
import io.kbserver.index.RetrievalEval.Report;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ConfigurableApplicationContext;

/** What the retrieval eval measures and when it refuses to report; the figures are {@link RetrievalEvalTest}'s. */
class RetrievalEvalReportTest {

    private static final String SAMPLE = "sample=../examples/sample-knowledge";
    private static final String GOLDEN = """
            queries:
              - query: "grace period for a fine"
                expected: [sample/concepts/late-fees.md]
            """;

    /** Embeddings without a provider; {@code vector} gives null for a text that could not be embedded. */
    private static class StubEmbeddings extends EmbeddingService {

        private final Function<String, float[]> vector;
        private final boolean queries;

        StubEmbeddings(KnowledgeIndexProperties properties, Function<String, float[]> vector, boolean queries) {
            super(IndexTestSupport.modelProvider(null), properties, "stub");
            this.vector = vector;
            this.queries = queries;
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public Optional<List<float[]>> embedDocuments(List<String> texts) {
            List<float[]> vectors = new java.util.ArrayList<>();
            texts.forEach(t -> vectors.add(vector.apply(t)));
            return Optional.of(vectors);
        }

        @Override
        public Optional<float[]> embedQuery(String query) {
            return queries ? Optional.of(EmbeddingStubs.vector(query)) : Optional.empty();
        }
    }

    private static Report withoutVectors(String golden) {
        return RetrievalEval.run(IndexTestSupport.buildIndex(SAMPLE), relations(), goldenSet(golden));
    }

    private static Report withVectors(String golden, Function<String, float[]> vector, boolean queries) {
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        return RetrievalEval.run(IndexTestSupport.buildIndex(SAMPLE, properties, new StubEmbeddings(properties, vector, queries)),
                relations(), goldenSet(golden));
    }

    private static ConceptRelations relations() {
        return new ConceptRelations(new DocumentRepository(RepositoryProperties.of(SAMPLE), new MarkdownParser()));
    }

    private static GoldenSet goldenSet(String yaml) {
        return GoldenSet.load(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void withoutVectorsOnlyKeywordSearchIsMeasured() {
        Report report = withoutVectors(GOLDEN);

        assertThat(report.figures()).extracting(Figure::mode).containsExactly(SearchMode.KEYWORD);
        assertThat(report.figure("golden", SearchMode.KEYWORD).recallAt5()).isEqualTo(1.0);
        assertThat(report.text()).contains("semantic and hybrid search not measured: no embedding provider chosen");
    }

    @Test
    void withVectorsEveryModeIsMeasured() {
        Report report = withVectors(GOLDEN, EmbeddingStubs::vector, true);

        assertThat(report.figures()).extracting(Figure::mode)
                .containsExactly(SearchMode.KEYWORD, SearchMode.SEMANTIC, SearchMode.HYBRID);
        assertThat(report.text()).contains("golden", "keyword", "semantic", "hybrid", "recall@5", "MRR")
                .doesNotContain("not measured");
    }

    /** The application as the server starts it, with the provider's API replaced by a stub. */
    private static Report throughTheApplication(StubHttpServer openRouter, String key, Path cache, String exclude) {
        try (ConfigurableApplicationContext application = RetrievalEval.application(SAMPLE, exclude, "openrouter", "", cache,
                "--knowledge.index.embeddings.openrouter.base-url=" + openRouter.url(), "--OPENROUTER_API_KEY=" + key)) {
            return RetrievalEval.run(application, goldenSet(GOLDEN));
        }
    }

    @Test
    void withAProviderEveryModeIsMeasured(@TempDir Path cache) {
        try (StubHttpServer openRouter = EmbeddingStubs.openRouter()) {
            Report report = throughTheApplication(openRouter, "eval-key", cache, "decisions,guides");

            assertThat(report.figures()).extracting(Figure::mode)
                    .containsExactly(SearchMode.KEYWORD, SearchMode.SEMANTIC, SearchMode.HYBRID);
            assertThat(report.text()).contains("embedding model: baai/bge-m3").doesNotContain("not measured", "eval-key");
            assertThat(report.stats().embeddedChunks()).isEqualTo(report.stats().chunkCount()).isPositive();
            assertThat(openRouter.requests.stream().flatMap(r -> EmbeddingStubs.texts(r).stream()))
                    .contains("grace period for a fine").noneMatch(text -> text.contains("ADR-001:"));
            assertThat(cache).isNotEmptyDirectory();
        }
    }

    @Test
    void aProviderWithoutAKeyFailsTheRun(@TempDir Path cache) {
        try (StubHttpServer openRouter = EmbeddingStubs.openRouter()) {
            assertThatThrownBy(() -> throughTheApplication(openRouter, "", cache, ""))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("Nothing measured")
                    .hasMessageContaining("no section has a vector");
        }
    }

    @Test
    void aMissingVectorFailsTheRun() {
        assertThatThrownBy(() -> withVectors(GOLDEN,
                text -> text.contains("Grace period") ? null : EmbeddingStubs.vector(text), true))
                .isInstanceOf(IllegalStateException.class).hasMessageMatching(".*only \\d+ of \\d+ sections have a vector.*");
    }

    @Test
    void anUnembeddedQueryFailsTheRun() {
        assertThatThrownBy(() -> withVectors(GOLDEN, EmbeddingStubs::vector, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not embedded").hasMessageContaining("grace period for a fine");
    }

    @Test
    void theRankIsThatOfTheFirstExpectedDocumentAmongTheTopFive() {
        Report report = withoutVectors("""
                queries:
                  - query: "grace period for a fine"
                    expected: [sample/concepts/late-fees.md]
                  - query: "grace period for a fine"
                    expected: [sample/no-such-page.md]
                """);

        Figure figure = report.figure("golden", SearchMode.KEYWORD);
        assertThat(figure.recallAt5()).isEqualTo(0.5);
        assertThat(figure.mrr()).isEqualTo(0.5 / figure.results().getFirst().rank());
        assertThat(figure.results().getLast().rank()).isZero();
        assertThat(report.text()).contains("MISS");
    }

    @Test
    void everydayQueriesAreReportedSeparately() {
        Report report = withoutVectors(GOLDEN + """
                everyday:
                  - query: "zebra"
                    expected: [sample/concepts/late-fees.md]
                  - query: "xylophone"
                    expected: [sample/concepts/catalogue.md]
                """);

        assertThat(report.figure("golden", SearchMode.KEYWORD).results()).hasSize(1);
        assertThat(report.figure("golden", SearchMode.KEYWORD).recallAt5()).isEqualTo(1.0);
        assertThat(report.figure("everyday", SearchMode.KEYWORD).results()).hasSize(2);
        assertThat(report.figure("everyday", SearchMode.KEYWORD).recallAt5()).isZero();
        report.requireFloors(1.0, 0.1); // the golden set alone decides
        assertThatThrownBy(() -> withoutVectors(GOLDEN.replace("late-fees", "catalogue")).requireFloors(1.0, 0.1))
                .isInstanceOf(AssertionError.class).hasMessageContaining("recall@5");
    }

    /** "reservations" is related to catalogue and membership, not to late fees. */
    @Test
    void relatedToLimitsTheResults() {
        String query = """
                queries:
                  - query: "unpaid fines and the grace period"
                    expected: [sample/concepts/late-fees.md]
                """;
        assertThat(withoutVectors(query).figure("golden", SearchMode.KEYWORD).recallAt5()).isEqualTo(1.0);

        Figure scoped = withoutVectors(query + "    relatedTo: reservations\n").figure("golden", SearchMode.KEYWORD);
        assertThat(scoped.recallAt5()).isZero();
        assertThat(scoped.results().getFirst().documents())
                .isSubsetOf("sample/concepts/reservations.md", "sample/concepts/catalogue.md", "sample/concepts/membership.md",
                        "sample/guides/renewals.md");
        assertThat(withoutVectors(query + "    relatedTo: Fines\n").figure("golden", SearchMode.KEYWORD).recallAt5())
                .isEqualTo(1.0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"no-such-page", "\"\""})
    void anUnknownRelatedToFailsTheRun(String relatedTo) {
        assertThatThrownBy(() -> withoutVectors(GOLDEN + "    relatedTo: " + relatedTo + "\n"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("relatedTo").hasMessageContaining("grace period for a fine");
    }

    @Test
    void anAmbiguousRelatedToFailsTheRun(@TempDir Path dir) throws IOException {
        for (String name : List.of("first", "second")) {
            Files.writeString(dir.resolve(name + ".md"),
                    "---\ntype: Concept\nnames: [Shared]\n---\n# " + name + "\n\nThe grace period of the " + name + " page.\n");
        }
        ConceptRelations shared = new ConceptRelations(
                new DocumentRepository(RepositoryProperties.of("two=" + dir), new MarkdownParser()));

        assertThatThrownBy(() -> RetrievalEval.run(IndexTestSupport.buildIndex("two=" + dir), shared,
                goldenSet(GOLDEN + "    relatedTo: Shared\n")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("several documents").hasMessageContaining("grace period for a fine");
    }

    /** A deprecated page is found only by status, so a search limited to it has no results. */
    @Test
    void aSearchWithoutResultsIsAMissNotAMissingVector(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("old.md"), "---\nstatus: deprecated\n---\n# Old\n\nThe former grace period.\n");
        Files.writeString(dir.resolve("new.md"), "# New\n\nThe grace period.\n");
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        ConceptRelations relations = new ConceptRelations(
                new DocumentRepository(RepositoryProperties.of("two=" + dir), new MarkdownParser()));
        KnowledgeIndexService index = IndexTestSupport.buildIndex("two=" + dir, properties,
                IndexTestSupport.recordingEmbeddings(properties, new java.util.ArrayList<>()));

        Report report = RetrievalEval.run(index, relations, goldenSet(GOLDEN + "    relatedTo: two/old.md\n"));

        assertThat(report.figures()).hasSize(3).allSatisfy(figure -> assertThat(figure.recallAt5()).isZero());
    }

    /** Otherwise the text could go to another provider than the one asked for. */
    @Test
    void theAskedProviderWinsOverTheOneOfTheEnvironment(@TempDir Path cache) {
        System.setProperty(EmbeddingProviderEnvironment.SELECTOR, "ollama");
        try (StubHttpServer openRouter = EmbeddingStubs.openRouter()) {
            assertThat(throughTheApplication(openRouter, "eval-key", cache, "").text()).contains("embedding model: baai/bge-m3");
        } finally {
            System.clearProperty(EmbeddingProviderEnvironment.SELECTOR);
        }
    }

    /** The provider fails for one query and works again right after: still no figure without a vector. */
    @ParameterizedTest
    @ValueSource(strings = {"", "    relatedTo: sample/concepts/late-fees.md\n"})
    void aQueryThatFailsOnceFailsTheRun(String relatedTo) {
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        StubEmbeddings failsOnce = new StubEmbeddings(properties, EmbeddingStubs::vector, true) {
            private boolean failed;

            @Override
            public Optional<float[]> embedQuery(String query) {
                boolean fails = !failed;
                failed = true;
                return fails ? Optional.empty() : super.embedQuery(query);
            }
        };
        KnowledgeIndexService index = IndexTestSupport.buildIndex(SAMPLE, properties, failsOnce);

        assertThatThrownBy(() -> RetrievalEval.run(index, relations(), goldenSet(GOLDEN + relatedTo)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not embedded");
    }
}
