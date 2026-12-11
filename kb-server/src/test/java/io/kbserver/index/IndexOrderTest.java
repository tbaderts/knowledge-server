package io.kbserver.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RepositoryProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Hits with equal scores rank the same whatever order the file system lists the files in
 * (KS-0008). Lucene breaks score ties by indexing order, so the index must not follow the
 * listing order, which is alphabetical on NTFS and arbitrary on Linux file systems.
 */
class IndexOrderTest {

    private static final String SAME_TEXT = """
            # Shelving

            Returned copies go back on the shelf by call number, then the trolley is emptied.
            """;

    @TempDir
    Path kb;

    @Test
    void tiedHitsRankTheSameWhateverTheListingOrder() throws IOException {
        for (String name : List.of("a-shelving.md", "b-shelving.md", "c-shelving.md")) {
            Files.writeString(kb.resolve(name), SAME_TEXT);
        }

        List<String> listed = hitPaths(index(false));
        List<String> reversed = hitPaths(index(true));

        assertTrue(listed.size() >= 3, "expected the three tied documents, got " + listed);
        assertEquals(listed, reversed, "tied hits must not follow the listing order");
        List<String> sorted = new ArrayList<>(listed);
        Collections.sort(sorted);
        assertEquals(sorted, listed, "ties rank by path");
    }

    private static List<String> hitPaths(KnowledgeIndexService index) {
        return index.search("shelf trolley call number", 10, null, null).hits().stream()
                .map(KnowledgeIndexService.SearchHit::path).toList();
    }

    /** An index over {@link #kb} whose document repository lists the files as walked, or reversed. */
    private KnowledgeIndexService index(boolean reverse) {
        KnowledgeIndexProperties properties = IndexTestSupport.bm25OnlyProperties();
        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(RepositoryProperties.of(kb.toString()), parser) {
            @Override
            public List<Path> findAllDocFiles() {
                List<Path> files = new ArrayList<>(super.findAllDocFiles());
                files.sort(null);
                if (reverse) {
                    Collections.reverse(files);
                }
                return files;
            }
        };
        KnowledgeIndexService index = new KnowledgeIndexService(repository, new SectionChunker(parser, properties),
                IndexTestSupport.disabledEmbeddings(properties), new ConceptLinks(repository),
                new ConceptRelations(repository));
        index.rebuild();
        return index;
    }
}
