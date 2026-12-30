package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.KnowledgeIndexService.SearchHit;
import io.kbserver.index.KnowledgeIndexService.SearchMode;
import io.kbserver.index.KnowledgeIndexService.SearchResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A search restricted to a set of document paths: both retrievers, and before the candidate window. */
class ScopedSearchTest {

    @TempDir
    Path root;

    /**
     * Embeddings without a model: a text about "north" points one way, about "south" another,
     * anything else a third; a query is embedded the same way.
     */
    private static final class CompassEmbeddings extends EmbeddingService {

        CompassEmbeddings(KnowledgeIndexProperties properties) {
            super(IndexTestSupport.modelProvider(null), properties, "compass-stub");
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public Optional<List<float[]>> embedDocuments(List<String> texts) {
            return Optional.of(texts.stream().map(CompassEmbeddings::vector).toList());
        }

        @Override
        public Optional<float[]> embedQuery(String query) {
            return Optional.of(vector(query));
        }

        private static float[] vector(String text) {
            String t = text.toLowerCase(java.util.Locale.ROOT);
            return t.contains("north") ? new float[] {1f, 0.1f, 0f}
                    : t.contains("south") ? new float[] {0.1f, 1f, 0f}
                    : new float[] {0f, 0.1f, 1f};
        }
    }

    @Test
    void pathsRestrictTheSemanticAndTheHybridRetriever() throws IOException {
        Path dir = Files.createDirectories(root.resolve("compass"));
        Files.writeString(dir.resolve("n1.md"), "# First\n\nThe north wall carries the main cable tray along its whole length.\n");
        Files.writeString(dir.resolve("n2.md"), "# Second\n\nOn the north side the ducts are fixed with brackets every two metres.\n");
        Files.writeString(dir.resolve("s1.md"), "# Third\n\nThe south wall has no tray at all, only a painted line on the floor.\n");

        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(RepositoryProperties.of("compass=" + dir), parser);
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        KnowledgeIndexService index = new KnowledgeIndexService(repository, new SectionChunker(parser, properties),
                new CompassEmbeddings(properties), new ConceptLinks(repository), new ConceptRelations(repository));
        index.rebuild();
        assertThat(index.getStats().vectorSearchEnabled()).isTrue();

        // unrestricted, the query vector is nearest to the two "north" documents
        SearchResponse everywhere = index.search("north", 2, null, null, null, null, null, null, SearchMode.SEMANTIC);
        assertThat(everywhere.usedVectorSearch()).isTrue();
        assertThat(everywhere.hits()).extracting(SearchHit::path)
                .containsExactlyInAnyOrder("compass/n1.md", "compass/n2.md");
        assertThat(everywhere.hits()).allMatch(h -> h.vectorRank() != null && h.keywordRank() == null);

        // restricted to the "south" document, the vector retriever returns that one and nothing else
        SearchResponse south = index.search("north", 5, null, null, null, null, null,
                Set.of("compass/s1.md"), SearchMode.SEMANTIC);
        assertThat(south.hits()).extracting(SearchHit::path).containsExactly("compass/s1.md");
        assertThat(south.hits().getFirst().vectorRank()).isEqualTo(1);

        // hybrid: neither retriever leaves the given paths
        SearchResponse hybrid = index.search("north", 5, null, null, null, null, null,
                Set.of("compass/n2.md", "compass/s1.md"), SearchMode.HYBRID);
        assertThat(hybrid.hits()).extracting(SearchHit::path)
                .containsExactly("compass/n2.md", "compass/s1.md");
        assertThat(hybrid.hits().getFirst().keywordRank()).isEqualTo(1);
        assertThat(hybrid.hits()).allMatch(h -> h.vectorRank() != null);

        assertThat(index.search("north", 5, null, null, null, null, null, Set.of(), SearchMode.HYBRID).hits()).isEmpty();
    }

    @Test
    void pathsAreAppliedBeforeTheCandidateWindow() throws IOException {
        Path dir = Files.createDirectories(root.resolve("crowd"));
        for (int i = 1; i <= 210; i++) {
            Files.writeString(dir.resolve("n%03d.md".formatted(i)),
                    "# Noise %d\n\nThe zimblat valve, zimblat valve, zimblat valve number %d.\n".formatted(i, i));
        }
        Files.writeString(dir.resolve("target.md"), """
                # Target

                A long section about inspection, cleaning, tensioning and storage, with many words about
                each of these steps, that mentions the zimblat valve exactly once somewhere in the middle
                before going on about intervals, cloths, gauges, racks, labels and logbooks at length.
                """);
        KnowledgeIndexService index = IndexTestSupport.buildIndex("crowd=" + dir);

        // with a window wide enough for everything, the target ranks behind all 210 noise sections
        SearchResponse all = index.search("zimblat valve", 300, null, null, null, null, null, null, SearchMode.KEYWORD);
        SearchHit target = all.hits().stream().filter(h -> h.path().equals("crowd/target.md")).findFirst().orElseThrow();
        assertThat(target.keywordRank()).isGreaterThan(200);

        // each retriever contributes 200 candidates: the target is not even among them
        SearchResponse top5 = index.search("zimblat valve", 5, null, null, null, null, null, null, SearchMode.KEYWORD);
        assertThat(top5.totalMatches()).isEqualTo(200);
        assertThat(top5.hits()).extracting(SearchHit::path).doesNotContain("crowd/target.md");

        // restricted to the target, the same topK finds it: the paths are part of the query
        SearchResponse scoped = index.search("zimblat valve", 5, null, null, null, null, null,
                Set.of("crowd/target.md"), SearchMode.KEYWORD);
        assertThat(scoped.hits()).extracting(SearchHit::path).containsOnly("crowd/target.md");
    }
}
