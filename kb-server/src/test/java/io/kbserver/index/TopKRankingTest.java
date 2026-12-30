package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import io.kbserver.index.KnowledgeIndexService.SearchHit;
import io.kbserver.index.KnowledgeIndexService.SearchMode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** {@code topK} only says how much of the ranking is returned; it never changes the ranking. */
class TopKRankingTest {

    /** Several, because a changed pool moves the top of the list for some queries only. */
    private static final List<String> QUERIES = List.of("overdue book reminder letter", "quiet window",
            "van", "archive catalogue", "renewal desk member", "zebra crossing copy", "branch jazz puzzle");
    private static final String[] WORDS = {"overdue", "book", "reminder", "letter", "shelf", "member",
            "branch", "copy", "catalogue", "desk", "return", "renewal", "van", "archive", "quiet", "window"};

    @TempDir
    static Path root;

    private static KnowledgeIndexService index;

    /**
     * Embeddings without a model that have nothing to do with the words, so that a section can rank
     * high in one retriever and low in the other: those are the ones a small pool loses.
     */
    private static final class UnrelatedEmbeddings extends EmbeddingService {

        UnrelatedEmbeddings(KnowledgeIndexProperties properties) {
            super(IndexTestSupport.modelProvider(null), properties, "unrelated-stub");
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public Optional<List<float[]>> embedDocuments(List<String> texts) {
            return Optional.of(texts.stream().map(UnrelatedEmbeddings::vector).toList());
        }

        @Override
        public Optional<float[]> embedQuery(String query) {
            return Optional.of(vector(query));
        }

        private static float[] vector(String text) {
            Random random = new Random(text.hashCode());
            float[] v = new float[16];
            for (int i = 0; i < v.length; i++) {
                v[i] = (float) random.nextGaussian();
            }
            return v;
        }
    }

    @BeforeAll
    static void buildIndex() throws IOException {
        Random random = new Random(18);
        for (int i = 0; i < 300; i++) {
            StringBuilder text = new StringBuilder("# Note " + i + "\n\n");
            for (int w = 0; w < 30; w++) {
                text.append(WORDS[random.nextInt(WORDS.length)]).append(' ');
            }
            Files.writeString(root.resolve("note-%03d.md".formatted(i)), text.append(".\n"));
        }
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        index = IndexTestSupport.buildIndex("notes=" + root, properties, new UnrelatedEmbeddings(properties));
    }

    @ParameterizedTest
    @EnumSource(SearchMode.class)
    void aShorterListIsTheTopOfALongerOne(SearchMode mode) {
        for (String query : QUERIES) {
            List<String> fifty = citations(query, 50, mode);
            List<String> twenty = citations(query, 20, mode);

            assertThat(fifty).as(query).hasSize(50);
            assertThat(twenty).as(query).isEqualTo(fifty.subList(0, 20));
            assertThat(citations(query, 5, mode)).as(query).isEqualTo(twenty.subList(0, 5));
        }
    }

    /**
     * A long section is indexed in several chunks that are merged into one hit, so a long list needs
     * more candidates than results.
     */
    @Test
    void aLongListIsFilledAlthoughChunksOfASectionAreMerged(@TempDir Path dir) throws IOException {
        for (int i = 0; i < 250; i++) {
            Files.writeString(dir.resolve("long-%03d.md".formatted(i)),
                    "# Long %d\n\n".formatted(i)
                            + ("The van visits every branch with returned books. ".repeat(140) + "\n\n").repeat(3));
        }
        KnowledgeIndexService longSections = IndexTestSupport.buildIndex("long=" + dir);
        assertThat(longSections.getStats().chunkCount()).as("at least three chunks per section").isGreaterThanOrEqualTo(750);

        assertThat(longSections.search("van branch", 200, null, null, SearchMode.KEYWORD).hits()).hasSize(200);
    }

    /** However many results are asked for, the work is bounded by the size of the index. */
    @ParameterizedTest
    @EnumSource(SearchMode.class)
    void aHugeTopKReturnsWhatThereIs(SearchMode mode) {
        assertThat(citations("book", Integer.MAX_VALUE, mode)).hasSizeBetween(200, 300);
    }

    private static List<String> citations(String query, int topK, SearchMode mode) {
        return index.search(query, topK, null, null, mode).hits().stream().map(SearchHit::citation).toList();
    }
}
