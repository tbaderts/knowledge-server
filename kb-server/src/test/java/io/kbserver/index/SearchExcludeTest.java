package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.KnowledgeIndexService.SearchHit;
import io.kbserver.index.KnowledgeIndexService.SearchMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Folders a repository leaves out of search ({@code search-exclude}). */
class SearchExcludeTest {

    @TempDir
    Path root;

    private final List<String> sent = new ArrayList<>();
    private DocumentRepository documents;
    private ConceptLinks links;
    private KnowledgeIndexService index;

    @BeforeEach
    void buildIndex() throws IOException {
        page("guide.md", "Guide", "The plinth of the shelf. See [the draft](drafts/new.md).");
        page("drafts/new.md", "New", "The plinth in a draft.");
        Path draft = root.resolve("drafts/new.md");
        Files.writeString(draft, "---\nrelations:\n  replaces: [../guide.md]\n---\n" + Files.readString(draft));
        page("drafts/deep/older.md", "Older", "The plinth in an older draft.");
        page("drafts-final/kept.md", "Kept", "The plinth in a folder with a similar name.");
        page("archive/old/gone.md", "Gone", "The plinth of long ago.");
        page("archive/recent.md", "Recent", "The plinth of last year.");
        documents = new DocumentRepository(new RepositoryProperties(List.of(
                new RepositoryProperties.Repo("library", root.toString(), List.of("drafts", "archive/old")))), new MarkdownParser());
        links = new ConceptLinks(documents);
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        index = IndexTestSupport.buildIndex(documents, properties, IndexTestSupport.recordingEmbeddings(properties, sent),
                new ConceptRelations(documents));
    }

    private void page(String path, String title, String text) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "# " + title + "\n\n" + text + "\n");
    }

    @ParameterizedTest
    @EnumSource(SearchMode.class)
    void aLeftOutFolderIsNotSearched(SearchMode mode) {
        assertThat(index.search("plinth", 20, null, null, mode).hits()).extracting(SearchHit::path)
                .containsExactlyInAnyOrder("library/guide.md", "library/drafts-final/kept.md", "library/archive/recent.md");
        assertThat(sent).hasSize(3).noneMatch(text -> text.contains("draft.") || text.contains("long ago"));
        assertThat(index.getStats().documentCount()).isEqualTo(3);
    }

    @Test
    void itsPagesStayReadable() {
        assertThat(documents.listAll()).extracting(DocumentRepository.DocMeta::path)
                .contains("library/drafts/new.md", "library/drafts/deep/older.md", "library/archive/old/gone.md").hasSize(6);
        assertThat(documents.readContent("library/drafts/new.md")).contains("The plinth in a draft.");
        assertThat(links.outgoing("library/guide.md")).singleElement()
                .satisfies(link -> assertThat(link.exists()).isTrue());
        assertThat(links.backlinks("library/drafts/new.md")).containsExactly("library/guide.md");
    }

    @Test
    void aLeftOutPageIsAStartForRelatedPagesButNoResult() {
        Set<String> scope = new ConceptRelations(documents).scope("library/drafts/new.md", 1);

        assertThat(scope).contains("library/drafts/new.md");
        assertThat(index.search("plinth", 20, null, null, null, null, null, scope, SearchMode.KEYWORD).hits())
                .extracting(SearchHit::path).containsExactly("library/guide.md");
    }

    private static List<String> searched(RepositoryProperties.Repo... repositories) {
        DocumentRepository repository = new DocumentRepository(new RepositoryProperties(List.of(repositories)), new MarkdownParser());
        return repository.findAllDocFiles().stream().filter(repository::searched).map(repository::relativize).distinct().toList();
    }

    @Test
    void aLinkIntoOrFromALeftOutFolderDoesNotBringItsPagesBack() throws IOException {
        Files.createSymbolicLink(root.resolve("current.md"), root.resolve("drafts/new.md"));
        Files.createSymbolicLink(root.resolve("unfinished"), root.resolve("drafts"));

        assertThat(searched(new RepositoryProperties.Repo("library", root.toString(), List.of("drafts"))))
                .contains("library/guide.md").doesNotContain("library/current.md");
        assertThat(searched(new RepositoryProperties.Repo("library", root.toString(), List.of("unfinished"))))
                .contains("library/guide.md").noneMatch(path -> path.startsWith("library/drafts/"));
    }

    @Test
    void theFolderOfOneRepositoryDoesNotHideAnotherRepository() {
        assertThat(searched(
                new RepositoryProperties.Repo("drafts", root.resolve("drafts").toString(), List.of()),
                new RepositoryProperties.Repo("library", root.toString(), List.of("drafts"))))
                .contains("drafts/new.md", "drafts/deep/older.md", "library/guide.md");
    }
}
