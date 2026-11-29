package io.kbserver.docs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.kbserver.docs.DocumentRepository.DocContent;
import io.kbserver.docs.DocumentRepository.DocMeta;
import io.kbserver.docs.DocumentRepository.DomainDocReadException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class DocumentRepositoryTest {

    @TempDir
    Path tempDir;

    private DocumentRepository repo;

    @BeforeEach
    void setUp() throws IOException {
        // Create a small doc tree
        Files.writeString(tempDir.resolve("readme.md"), "# Hello\n\n**Version:** 1.0\n**Status:** Active\n\nThis is a test document.");
        Files.createDirectories(tempDir.resolve("sub"));
        Files.writeString(tempDir.resolve("sub/guide.md"), "# Guide\nGuide content here.");
        Files.writeString(tempDir.resolve("sub/notes.txt"), "Not markdown."); // excluded: OKF bundles are markdown
        Files.writeString(tempDir.resolve("image.png"), "not a doc"); // should be excluded
        Files.writeString(tempDir.resolve("index.md"), "# Index\n\n- [Readme](readme.md)\n"); // reserved
        Files.writeString(tempDir.resolve("sub/concept.md"), """
                ---
                type: Capability
                title: "Order Capture"
                description: "Taking orders in."
                tags: [orders]
                status: draft
                maturity: implemented
                ---
                # Order Capture

                Body.
                """);

        // Create MarkdownParser instance for DocumentRepository
        MarkdownParser markdownParser = new MarkdownParser();
        repo = new DocumentRepository(io.kbserver.docs.RepositoryProperties.of(tempDir.toAbsolutePath().toString()), markdownParser);
    }

    @Nested
    class ListAll {

        @Test
        void shouldListOnlyDocFiles() {
            List<DocMeta> docs = repo.listAll();

            assertThat(docs).extracting(DocMeta::name)
                    .containsExactlyInAnyOrder("readme.md", "guide.md", "concept.md", "index.md");
        }

        @Test
        void onlyMarkdownAndReservedFlagged() {
            List<DocMeta> docs = repo.listAll();

            assertThat(docs).noneMatch(d -> d.name().endsWith(".txt"));
            assertThat(docs).filteredOn(d -> d.name().equals("index.md"))
                    .singleElement().extracting(DocMeta::concept).isEqualTo(false);
            assertThat(docs).filteredOn(d -> !d.name().equals("index.md"))
                    .allMatch(DocMeta::concept);
        }

        @Test
        void listsOkfMetadataAndLegacyMetadata() {
            List<DocMeta> docs = repo.listAll();

            DocMeta concept = docs.stream().filter(d -> d.name().equals("concept.md")).findFirst().orElseThrow();
            assertThat(concept.okf().type()).isEqualTo("Capability");
            assertThat(concept.okf().title()).isEqualTo("Order Capture");
            assertThat(concept.okf().description()).isEqualTo("Taking orders in.");
            assertThat(concept.okf().tags()).containsExactly("orders");
            assertThat(concept.okf().maturity()).isEqualTo("implemented");
            assertThat(concept.okf().trustTier()).isEqualTo("unverified");
            assertThat(concept.status()).isEqualTo("draft");

            DocMeta legacy = docs.stream().filter(d -> d.name().equals("readme.md")).findFirst().orElseThrow();
            assertThat(legacy.okf().type()).isNull();
            assertThat(legacy.status()).isEqualTo("Active");
            assertThat(legacy.version()).isEqualTo("1.0");
        }

        @Test
        void listsDocumentsWithBrokenFrontMatter() throws IOException {
            Files.writeString(tempDir.resolve("broken.md"), "---\ntags: [unclosed\n---\n# Broken\n");

            DocMeta broken = repo.listAll().stream().filter(d -> d.name().equals("broken.md")).findFirst().orElseThrow();
            assertThat(broken.okf().type()).isNull();
            assertThat(broken.concept()).isTrue();
        }

        @Test
        void shouldIncludeFileSizeAndModifiedTime() {
            List<DocMeta> docs = repo.listAll();
            for (DocMeta doc : docs) {
                assertThat(doc.size()).isGreaterThan(0);
                assertThat(doc.lastModifiedIso()).isNotBlank();
            }
        }
    }

    @Nested
    class ReadContent {

        @Test
        void shouldReadFileContent() {
            String content = repo.readContent("readme.md");
            assertThat(content).contains("# Hello");
        }

        @Test
        void shouldReadSubdirectoryFile() {
            String content = repo.readContent("sub/guide.md");
            assertThat(content).contains("Guide content");
        }

        @Test
        void readBodyBlanksFrontMatterKeepingLines() {
            String raw = repo.readContent("sub/concept.md");
            String body = repo.readBody("sub/concept.md");
            assertThat(body).doesNotContain("type: Capability").contains("# Order Capture");
            assertThat(body.split("\n", -1)).hasSameSizeAs(raw.split("\n", -1));
        }

        @Test
        void shouldThrowOnMissingFile() {
            assertThatThrownBy(() -> repo.readContent("nonexistent.md"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("not found");
        }
    }

    @Nested
    class ResolveAgainstBases {

        @Test
        void shouldResolveDirectRelativePath() {
            Path resolved = repo.resolveAgainstBases("readme.md");
            assertThat(resolved).isNotNull();
            assertThat(resolved.getFileName().toString()).isEqualTo("readme.md");
        }

        @Test
        void shouldResolvePathWithBaseDirPrefix() {
            String baseName = tempDir.getFileName().toString();
            Path resolved = repo.resolveAgainstBases(baseName + "/readme.md");
            assertThat(resolved).isNotNull();
        }

        @Test
        void shouldReturnNullForPathTraversalAttempt() {
            Path resolved = repo.resolveAgainstBases("../../etc/passwd");
            assertThat(resolved).isNull();
        }

        @Test
        void shouldReturnNullForMissingFile() {
            Path resolved = repo.resolveAgainstBases("missing.md");
            assertThat(resolved).isNull();
        }
    }

    @Nested
    class FindAllDocFiles {

        @Test
        void shouldFindAllDocFilesRecursively() {
            List<Path> files = repo.findAllDocFiles();
            assertThat(files).hasSize(4);
        }

        @Test
        void shouldExcludeNonDocFiles() {
            List<Path> files = repo.findAllDocFiles();
            assertThat(files).noneMatch(p -> p.getFileName().toString().endsWith(".png"));
        }
    }

    @Nested
    class Relativize {

        @Test
        void shouldProduceBaseNamePrefixedPath() {
            Path file = tempDir.resolve("readme.md");
            String relative = repo.relativize(file);
            assertThat(relative).endsWith("/readme.md");
            assertThat(relative).contains(tempDir.getFileName().toString());
        }
    }

    @Nested
    class Clamp {

        @Test
        void shouldClampToRange() {
            assertThat(DocumentRepository.clamp(5, 0, 10)).isEqualTo(5);
            assertThat(DocumentRepository.clamp(-1, 0, 10)).isEqualTo(0);
            assertThat(DocumentRepository.clamp(15, 0, 10)).isEqualTo(10);
        }
    }

    /** Documents that moved (listing their former path under aliases) stay readable under their old ids. */
    @Nested
    class MovedDocuments {

        private DocumentRepository moved;
        private String baseName;

        @BeforeEach
        void createMovedDoc() throws IOException {
            Files.createDirectories(tempDir.resolve("domain/concepts"));
            Files.writeString(tempDir.resolve("domain/concepts/order-lifecycle.md"), """
                    ---
                    type: Specification
                    title: "Order Lifecycle"
                    description: "States of an order."
                    tags: [orders]
                    status: draft
                    aliases: [old-concepts/order-lifecycle]
                    ---
                    # Order Lifecycle

                    Moved body.
                    """);
            moved = new DocumentRepository(io.kbserver.docs.RepositoryProperties.of(tempDir.toAbsolutePath().toString()), new MarkdownParser());
            baseName = tempDir.getFileName().toString();
        }

        @Test
        void resolvesFormerIdThroughAliases() {
            for (String requested : List.of("old-concepts/order-lifecycle.md", "old-concepts/order-lifecycle",
                    baseName + "/old-concepts/order-lifecycle.md")) {
                DocumentRepository.ResolvedDoc doc = moved.readResolved(requested);
                assertThat(doc.path()).as(requested).isEqualTo(baseName + "/domain/concepts/order-lifecycle.md");
                assertThat(doc.movedFrom()).as(requested).isEqualTo(requested);
                assertThat(doc.content()).contains("Moved body.");
            }
            assertThat(moved.readContent("old-concepts/order-lifecycle.md")).contains("Moved body.");
        }

        @Test
        void currentPathIsNotAMove() {
            DocumentRepository.ResolvedDoc doc = moved.readResolved("domain/concepts/order-lifecycle.md");
            assertThat(doc.movedFrom()).isNull();
            assertThat(doc.content()).contains("Moved body.");
        }

        @Test
        void unknownIdStillNotFound() {
            assertThatThrownBy(() -> moved.readResolved("old-concepts/never-existed.md"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("not found");
        }

        @Test
        void categoryFallsBackToTopLevelFolder() {
            DocMeta lifecycle = moved.listAll().stream()
                    .filter(d -> d.name().equals("order-lifecycle.md")).findFirst().orElseThrow();
            assertThat(lifecycle.category()).isEqualTo("domain");
            DocMeta rootDoc = moved.listAll().stream()
                    .filter(d -> d.name().equals("readme.md")).findFirst().orElseThrow();
            assertThat(rootDoc.category()).isNull();
        }
    }

    /** Named knowledge repositories. */
    @Nested
    class Repositories {

        @Test
        void missingRepositoryIsUnavailableNotFatal() throws IOException {
            Path present = Files.createDirectories(tempDir.resolve("present"));
            Files.writeString(present.resolve("page.md"), "# Page\n\nHere.\n");
            Path missing = tempDir.resolve("not-there");

            Logger logger = (Logger) LoggerFactory.getLogger(DocumentRepository.class);
            ListAppender<ILoggingEvent> logs = new ListAppender<>();
            logs.start();
            logger.addAppender(logs);
            DocumentRepository repository;
            try {
                repository = new DocumentRepository(
                        RepositoryProperties.of("docs=" + present, "absent=" + missing), new MarkdownParser());
            } finally {
                logger.detachAppender(logs);
            }
            assertThat(logs.list)
                    .filteredOn(e -> e.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .anySatisfy(m -> assertThat(m).contains("Knowledge repository 'absent' unavailable")
                            .contains(missing.toAbsolutePath().normalize().toString()));

            assertThat(repository.getRepositories())
                    .extracting(KnowledgeRepository::name, KnowledgeRepository::available)
                    .containsExactly(tuple("docs", true), tuple("absent", false));
            assertThat(repository.listAll()).extracting(DocMeta::path).containsExactly("docs/page.md");
            assertThat(repository.listAll().getFirst().repository()).isEqualTo("docs");
        }

        @Test
        void nameIsThePathPrefixAndFilter() throws IOException {
            Path a = Files.createDirectories(tempDir.resolve("some/dir/a"));
            Path b = Files.createDirectories(tempDir.resolve("b"));
            Files.writeString(a.resolve("one.md"), "# One\n");
            Files.writeString(b.resolve("two.md"), "# Two\n");

            DocumentRepository repository = new DocumentRepository(
                    RepositoryProperties.of("first=" + a, "second=" + b), new MarkdownParser());

            assertThat(repository.listAll()).extracting(DocMeta::path).containsExactly("first/one.md", "second/two.md");
            assertThat(repository.listAll("second")).extracting(DocMeta::path).containsExactly("second/two.md");
            assertThat(repository.readContent("first/one.md")).contains("# One");
            assertThat(repository.repositoryOf("second/two.md")).contains("second");
            assertThat(repository.hasRepository("first")).isTrue();
            assertThat(repository.hasRepository("third")).isFalse();
        }

        @Test
        void invalidOrDuplicateNamesAreRejected() {
            assertThatThrownBy(() -> RepositoryProperties.of("Bad Name=/tmp"))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Bad Name");
            assertThatThrownBy(() -> RepositoryProperties.of("same=/tmp/a", "same=/tmp/b"))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("same");
        }

        @Test
        void unsetSlotsAreIgnored() {
            // An optional compose slot left unset binds as an entry with a blank name and path.
            RepositoryProperties props = new RepositoryProperties(List.of(
                    new RepositoryProperties.Repo("first", "/tmp/a"),
                    new RepositoryProperties.Repo("", ""),
                    new RepositoryProperties.Repo(null, null)));
            assertThat(props.repositories()).extracting(RepositoryProperties.Repo::name).containsExactly("first");
            // half-configured is still an error
            assertThatThrownBy(() -> new RepositoryProperties(List.of(new RepositoryProperties.Repo("second", ""))))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("second");
            assertThatThrownBy(() -> new RepositoryProperties(List.of(new RepositoryProperties.Repo("", "/tmp/b"))))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
