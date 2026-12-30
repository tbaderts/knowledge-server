package io.kbserver.api;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.index.IndexTestSupport;
import io.kbserver.index.KnowledgeIndexProperties;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.index.SectionChunker;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The JSON the KB explorer consumes from {@code /api/kb}. */
class KnowledgeApiControllerTest {

    @TempDir
    static Path kb;

    static WebTestClient client;

    @BeforeAll
    static void setUp() throws IOException {
        Files.writeString(kb.resolve("capture.md"), """
                ---
                type: Capability
                title: "Widget Intake"
                description: "Accepting widgets."
                tags: [widgets, intake]
                status: draft
                maturity: implemented
                stale_after: "2020-01-01T00:00:00Z"
                sources:
                  - resource: "repo:widgets/Main.java"
                  - resource: /legacy.md
                # a YAML comment that is not a heading
                ---
                # Widget Intake

                **Status:** Active

                ## Behaviour

                Widgets are counted at the dock, labelled and stored in bins by the morning shift.
                See the [legacy spec](legacy.md) and [gone](missing.md).
                """);
        Files.writeString(kb.resolve("legacy.md"), """
                # Legacy Spec

                **Version:** 1.0
                **Status:** Complete

                Widgets are mentioned here as well, in a document without front matter at all.
                """);
        Files.writeString(kb.resolve("index.md"), "# Index\n\n- [Widget Intake](capture.md)\n");

        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(io.kbserver.docs.RepositoryProperties.of(kb.toString()), parser);
        KnowledgeIndexProperties properties = IndexTestSupport.bm25OnlyProperties();
        KnowledgeIndexService index = new KnowledgeIndexService(repository, new SectionChunker(parser, properties),
                IndexTestSupport.disabledEmbeddings(properties), new ConceptLinks(repository),
                new io.kbserver.docs.ConceptRelations(repository));
        index.rebuild();
        client = WebTestClient.bindToController(
                new KnowledgeApiController(repository, parser, index, new ConceptLinks(repository),
                        new io.kbserver.docs.ConceptRelations(repository))).build();
        base = kb.getFileName().toString();

        // a second, separate repository for the relations endpoint
        Files.writeString(rel.resolve("alpha.md"), """
                ---
                type: Concept
                title: "Alpha"
                names: [Fines, Late fees]
                relations:
                  uses: [beta.md, no-such-thing]
                ---
                # Alpha

                Alpha uses beta.
                """);
        Files.writeString(rel.resolve("beta.md"), """
                ---
                type: Concept
                title: "Beta"
                ---
                # Beta

                Beta is used.
                """);
        // no title: the response carries a null title for it
        Files.writeString(rel.resolve("gamma.md"), """
                ---
                type: Concept
                relations:
                  mentions: [alpha.md]
                ---
                Gamma mentions alpha.
                """);
        DocumentRepository relRepository = new DocumentRepository(
                io.kbserver.docs.RepositoryProperties.of("rel=" + rel), parser);
        KnowledgeIndexService relIndex = new KnowledgeIndexService(relRepository, new SectionChunker(parser, properties),
                IndexTestSupport.disabledEmbeddings(properties), new ConceptLinks(relRepository),
                new io.kbserver.docs.ConceptRelations(relRepository));
        relIndex.rebuild();
        relClient = WebTestClient.bindToController(
                new KnowledgeApiController(relRepository, parser, relIndex, new ConceptLinks(relRepository),
                        new io.kbserver.docs.ConceptRelations(relRepository))).build();
    }

    @TempDir
    static Path rel;

    static WebTestClient relClient;

    private static WebTestClient.BodyContentSpec relations(String path) {
        return relClient.get().uri(b -> b.path("/api/kb/documents/relations").queryParam("path", path).build())
                .exchange().expectStatus().isOk().expectBody();
    }

    @Test
    void relationsEndpointListsDeclaredRelations() {
        relations("rel/alpha.md")
                .jsonPath("$.outgoing.length()").isEqualTo(2)
                .jsonPath("$.outgoing[0].relation").isEqualTo("uses")
                .jsonPath("$.outgoing[0].target").isEqualTo("rel/beta.md")
                .jsonPath("$.outgoing[0].title").isEqualTo("Beta")
                .jsonPath("$.outgoing[1].relation").isEqualTo("uses")
                .jsonPath("$.outgoing[1].target").isEmpty()
                .jsonPath("$.outgoing[1].title").isEmpty()
                .jsonPath("$.outgoing[1].targetText").isEqualTo("no-such-thing")
                // a source without a title: the path is there, the title is null
                .jsonPath("$.incoming.length()").isEqualTo(1)
                .jsonPath("$.incoming[0].relation").isEqualTo("mentions")
                .jsonPath("$.incoming[0].source").isEqualTo("rel/gamma.md")
                .jsonPath("$.incoming[0].title").isEmpty();
    }

    @Test
    void relationsEndpointListsIncomingRelations() {
        relations("rel/beta.md")
                .jsonPath("$.incoming.length()").isEqualTo(1)
                .jsonPath("$.incoming[0].relation").isEqualTo("uses")
                .jsonPath("$.incoming[0].source").isEqualTo("rel/alpha.md")
                .jsonPath("$.incoming[0].title").isEqualTo("Alpha")
                .jsonPath("$.outgoing.length()").isEqualTo(0);
    }

    @Test
    void relationsEndpointReturnsNames() {
        relations("rel/alpha.md")
                .jsonPath("$.names.length()").isEqualTo(2)
                .jsonPath("$.names[0]").isEqualTo("Fines")
                .jsonPath("$.names[1]").isEqualTo("Late fees");
        relations("rel/beta.md").jsonPath("$.names.length()").isEqualTo(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"rel/unknown.md", "nope/unknown.md", "../../etc/passwd", "rel/../../etc/passwd"})
    void relationsEndpointIsEmptyForUnknownPaths(String path) {
        relations(path)
                .jsonPath("$.names.length()").isEqualTo(0)
                .jsonPath("$.outgoing.length()").isEqualTo(0)
                .jsonPath("$.incoming.length()").isEqualTo(0);
    }

    static String base;

    @Test
    void documentsCarryOkfSources() {
        client.get().uri("/api/kb/documents").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[?(@.name == 'capture.md')].okf.sources[0]").isEqualTo("repo:widgets/Main.java")
                .jsonPath("$[?(@.name == 'capture.md')].okf.sources[1]").isEqualTo("/legacy.md");
    }

    @Test
    void linksEndpointListsOutgoingAndBacklinks() {
        client.get().uri(b -> b.path("/api/kb/documents/links").queryParam("path", base + "/capture.md").build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.outgoing.length()").isEqualTo(2)
                .jsonPath("$.outgoing[0].target").isEqualTo(base + "/legacy.md")
                .jsonPath("$.outgoing[0].exists").isEqualTo(true)
                .jsonPath("$.outgoing[1].target").isEqualTo(base + "/missing.md")
                .jsonPath("$.outgoing[1].exists").isEqualTo(false)
                // index.md links to capture.md but is navigation, not a citation
                .jsonPath("$.backlinks.length()").isEqualTo(0);
        client.get().uri(b -> b.path("/api/kb/documents/links").queryParam("path", base + "/legacy.md").build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.backlinks[0]").isEqualTo(base + "/capture.md");
        client.get().uri(b -> b.path("/api/kb/documents/links").queryParam("path", "nope/unknown.md").build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.outgoing.length()").isEqualTo(0)
                .jsonPath("$.backlinks.length()").isEqualTo(0);
    }

    @Test
    void documentsCarryOkfMetadataAndConceptFlag() {
        client.get().uri("/api/kb/documents").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[?(@.name == 'capture.md')].status").isEqualTo("draft")
                .jsonPath("$[?(@.name == 'capture.md')].concept").isEqualTo(true)
                .jsonPath("$[?(@.name == 'capture.md')].okf.type").isEqualTo("Capability")
                .jsonPath("$[?(@.name == 'capture.md')].okf.title").isEqualTo("Widget Intake")
                .jsonPath("$[?(@.name == 'capture.md')].okf.tags[0]").isEqualTo("widgets")
                .jsonPath("$[?(@.name == 'capture.md')].okf.legacyStatus").isEqualTo("Active")
                .jsonPath("$[?(@.name == 'capture.md')].okf.trustTier").isEqualTo("unverified")
                .jsonPath("$[?(@.name == 'capture.md')].okf.stale").isEqualTo(true)
                .jsonPath("$[?(@.name == 'capture.md')].okf.maturity").isEqualTo("implemented")
                .jsonPath("$[?(@.name == 'legacy.md')].status").isEqualTo("Complete")
                .jsonPath("$[?(@.name == 'legacy.md')].version").isEqualTo("1.0")
                .jsonPath("$[?(@.name == 'legacy.md')].okf.type")
                .value(v -> org.assertj.core.api.Assertions.assertThat((java.util.List<?>) v).containsOnlyNulls())
                .jsonPath("$[?(@.name == 'legacy.md')].okf.legacyStatus").isEqualTo("Complete")
                .jsonPath("$[?(@.name == 'index.md')].concept").isEqualTo(false);
    }

    @Test
    void sectionsIgnoreFrontMatter() {
        String base = kb.getFileName().toString();
        client.get().uri(b -> b.path("/api/kb/documents/sections").queryParam("path", base + "/capture.md").build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[0].title").isEqualTo("Widget Intake")
                .jsonPath("$[0].lineNumber").isEqualTo(14); // the file line of "# Widget Intake"
    }

    /** Real documents next to the repository: only the confinement keeps them from being served. */
    @Test
    void documentOutsideTheRepositoryIs404(@TempDir Path parent) throws IOException {
        Path repo = Files.createDirectory(parent.resolve("inside"));
        Files.writeString(repo.resolve("in.md"), "# In\n\nServed.\n");
        Path outside = Files.writeString(parent.resolve("outside.md"), "# Out\n\nNot for clients.\n");
        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(io.kbserver.docs.RepositoryProperties.of("inside=" + repo), parser);
        WebTestClient confined = WebTestClient.bindToController(new KnowledgeApiController(repository, parser,
                IndexTestSupport.buildIndex("inside=" + repo), new ConceptLinks(repository),
                new io.kbserver.docs.ConceptRelations(repository))).build();

        for (String endpoint : new String[] {"/api/kb/documents/read", "/api/kb/documents/sections"}) {
            confined.get().uri(b -> b.path(endpoint).queryParam("path", "inside/in.md").build())
                    .exchange().expectStatus().isOk();
            for (String path : new String[] {"../outside.md", "inside/../outside.md", "inside/../../inside/../outside.md", outside.toString()}) {
                confined.get().uri(b -> b.path(endpoint).queryParam("path", path).build())
                        .exchange().expectStatus().isNotFound()
                        .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
            }
        }
    }

    /** Missing, escaping, absolute, not a document, and not a valid path at all: all look the same. */
    @ParameterizedTest
    @ValueSource(strings = {"nope/unknown.md", "../../etc/passwd", "/etc/passwd", "../outside.md", "secret.env", "bad\0name.md"})
    void missingDocumentIs404ProblemJson(String path) throws IOException {
        Files.writeString(kb.resolve("secret.env"), "KEY=1\n");
        for (String endpoint : new String[] {"/api/kb/documents/read", "/api/kb/documents/sections"}) {
            client.get().uri(b -> b.path(endpoint).queryParam("path", "{path}").build(path))
                    .exchange().expectStatus().isNotFound()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                    .expectBody()
                    .jsonPath("$.title").isEqualTo("Document not found")
                    .jsonPath("$.status").isEqualTo(404)
                    .jsonPath("$.detail").value(d -> org.assertj.core.api.Assertions.assertThat((String) d)
                            .contains(path).doesNotContain(kb.toString()));
        }
    }

    @ParameterizedTest
    @CsvSource({"keyword, 0", "keyword, -1", "semantic, 0", "semantic, -1", "hybrid, 0", "hybrid, -1"})
    void topKBelowOneIs400ProblemJson(String mode, int topK) {
        client.get().uri(b -> b.path("/api/kb/search/" + mode).queryParam("query", "widgets").queryParam("topK", topK).build())
                .exchange().expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Invalid topK")
                .jsonPath("$.status").isEqualTo(400)
                .jsonPath("$.detail").isEqualTo("topK must be at least 1, was " + topK);
    }

    @ParameterizedTest
    @CsvSource({"keyword, 1", "hybrid, 1", "semantic, 0"}) // no embeddings here: semantic search finds nothing
    void topKOfOneReturnsAtMostOneHit(String mode, int hits) {
        client.get().uri(b -> b.path("/api/kb/search/" + mode).queryParam("query", "widgets").queryParam("topK", 1).build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(hits);
    }

    @Test
    void searchEndpointsFilterByTypeAndTag() {
        client.get().uri(b -> b.path("/api/kb/search/keyword").queryParam("query", "widgets")
                        .queryParam("filterType", "Capability").build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(2) // metadata chunk and the Behaviour section of capture.md
                .jsonPath("$[0].path").value(p -> org.assertj.core.api.Assertions.assertThat((String) p).endsWith("capture.md"));
        client.get().uri(b -> b.path("/api/kb/search/hybrid").queryParam("query", "widgets")
                        .queryParam("filterTag", "intake").build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$[*].path").value(paths -> org.assertj.core.api.Assertions.assertThat(paths.toString())
                        .contains("capture.md").doesNotContain("legacy.md"));
        client.get().uri(b -> b.path("/api/kb/search/semantic").queryParam("query", "widgets")
                        .queryParam("filterType", "Capability").build())
                .exchange().expectStatus().isOk();
    }

    /** Several named knowledge repositories. */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Repositories {

        WebTestClient multi;

        @BeforeAll
        void setUp() throws IOException {
            Path root = Files.createTempDirectory("kb-api-repositories");
            Path alpha = Files.createDirectories(root.resolve("a"));
            Path beta = Files.createDirectories(root.resolve("b"));
            Files.writeString(alpha.resolve("gadgets.md"), "# Gadgets\n\n## Steps\n\nGadgets ride the trellisbar conveyor before packing.\n");
            Files.writeString(beta.resolve("gizmos.md"), "# Gizmos\n\n## Shelving\n\nGizmos rest on trellisbar shelves in the cold room.\n");

            MarkdownParser parser = new MarkdownParser();
            DocumentRepository repository = new DocumentRepository(io.kbserver.docs.RepositoryProperties.of(
                    "alpha=" + alpha, "beta=" + beta, "ghost=" + root.resolve("missing")), parser);
            KnowledgeIndexProperties properties = IndexTestSupport.bm25OnlyProperties();
            KnowledgeIndexService index = new KnowledgeIndexService(repository, new SectionChunker(parser, properties),
                    IndexTestSupport.disabledEmbeddings(properties), new ConceptLinks(repository),
                new io.kbserver.docs.ConceptRelations(repository));
            index.rebuild();
            multi = WebTestClient.bindToController(
                    new KnowledgeApiController(repository, parser, index, new ConceptLinks(repository),
                            new io.kbserver.docs.ConceptRelations(repository))).build();
        }

        @ParameterizedTest
        @ValueSource(strings = {"keyword", "semantic", "hybrid"})
        void searchFiltersByRepository(String mode) {
            multi.get().uri(b -> b.path("/api/kb/search/" + mode).queryParam("query", "trellisbar")
                            .queryParam("repository", "beta").build())
                    .exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$[?(@.repository != 'beta')]").doesNotExist();
            if (!mode.equals("semantic")) { // no embeddings in tests: semantic search returns nothing
                multi.get().uri(b -> b.path("/api/kb/search/" + mode).queryParam("query", "trellisbar")
                                .queryParam("repository", "beta").build())
                        .exchange().expectStatus().isOk().expectBody()
                        .jsonPath("$.length()").isEqualTo(1)
                        .jsonPath("$[0].path").isEqualTo("beta/gizmos.md")
                        .jsonPath("$[0].repository").isEqualTo("beta");
                multi.get().uri(b -> b.path("/api/kb/search/" + mode).queryParam("query", "trellisbar").build())
                        .exchange().expectStatus().isOk().expectBody()
                        .jsonPath("$.length()").isEqualTo(2);
            }
        }

        @Test
        void documentsFilterByRepository() {
            multi.get().uri(b -> b.path("/api/kb/documents").queryParam("repository", "alpha").build())
                    .exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.length()").isEqualTo(1)
                    .jsonPath("$[0].path").isEqualTo("alpha/gadgets.md")
                    .jsonPath("$[0].repository").isEqualTo("alpha");
        }

        @ParameterizedTest
        @ValueSource(strings = {"/api/kb/search/keyword", "/api/kb/search/semantic", "/api/kb/search/hybrid", "/api/kb/documents"})
        void unknownRepositoryIs400ProblemJson(String endpoint) {
            multi.get().uri(b -> b.path(endpoint).queryParam("query", "trellisbar")
                            .queryParam("repository", "gamma").build())
                    .exchange().expectStatus().isBadRequest()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(400)
                    .jsonPath("$.detail").isEqualTo("Unknown repository 'gamma'. Known: alpha, beta, ghost");
        }

        @Test
        void listRepositories() {
            multi.get().uri("/api/kb/repositories").exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.length()").isEqualTo(3)
                    .jsonPath("$[0].name").isEqualTo("alpha")
                    .jsonPath("$[0].available").isEqualTo(true)
                    .jsonPath("$[0].documentCount").isEqualTo(1)
                    .jsonPath("$[2].name").isEqualTo("ghost")
                    .jsonPath("$[2].available").isEqualTo(false)
                    .jsonPath("$[2].documentCount").isEqualTo(0)
                    .jsonPath("$[0].path").doesNotExist();
        }
    }
}
