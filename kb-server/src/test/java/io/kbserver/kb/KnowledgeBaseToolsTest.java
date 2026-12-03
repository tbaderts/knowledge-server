package io.kbserver.kb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.KnowledgeIndexProperties;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.index.SectionChunker;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

class KnowledgeBaseToolsTest {

    @TempDir
    static Path kb;

    static KnowledgeBaseTools tools;
    static String docPath;

    @BeforeAll
    static void setUp() throws IOException {
        Files.writeString(kb.resolve("lifecycle.md"), """
                # Order Lifecycle

                **Version:** 2.0
                **Status:** Complete
                **Category:** concepts

                Describes how orders move through their lifecycle states in the system.

                ## Order States

                An order starts in New, can become PartiallyFilled after an execution,
                and ends in Filled, Cancelled or Rejected depending on the flow.

                ## Cancellation

                A cancel request moves the order to PendingCancel until it is confirmed
                by the downstream venue, after which it becomes Cancelled permanently.
                """);

        Files.writeString(kb.resolve("x-capture.md"), """
                ---
                type: Capability
                title: "Widget Intake"
                description: "Accepting widgets from suppliers at the receiving dock."
                tags: [widgets, intake]
                status: draft
                maturity: implemented
                generated: { by: claude-code/claude-opus-5-5, at: "2026-10-27T17:30:00Z" }
                sources:
                  - resource: "repo:zzyzx/Main.java"
                ---
                # Widget Intake

                ## Requirements

                - [FR-001 Count widgets](x-fr-001.md)
                - [Gone](x-missing.md)

                ## Behaviour

                Widgets are counted, labelled and stored in bins at the receiving dock every morning.
                """);
        Files.writeString(kb.resolve("x-fr-001.md"), """
                ---
                type: Requirement
                title: "Count widgets"
                description: "Every received widget is counted."
                tags: [widgets]
                status: draft
                id: FR-001
                priority: must
                implementation: implemented
                capability: /x-capture.md
                updated: "2026-10-01T00:00:00Z"
                verified: { by: "human:reviewer", at: "2026-10-27T18:00:00Z" }
                ---
                # FR-001 Count widgets

                Part of [Widget Intake](x-capture.md). Counting happens on the conveyor.
                """);
        Files.createDirectories(kb.resolve("domain"));
        Files.writeString(kb.resolve("domain/relocated.md"), """
                ---
                type: Specification
                title: "Relocated Spec"
                description: "A document that moved."
                tags: [moved]
                status: draft
                aliases: [old-folder/relocated]
                ---
                # Relocated Spec

                The relocated spec mentions quuxwidget handling.
                """);
        Files.writeString(kb.resolve("x-retired.md"), """
                ---
                type: Specification
                title: "Retired Spec"
                description: "Superseded design."
                tags: [old]
                status: deprecated
                superseded_by: /domain/relocated.md
                ---
                # Retired Spec

                The retired spec described zorbleflux storage that was never built.
                """);
        Files.writeString(kb.resolve("index.md"), "# Index\n\n- [Widget Intake](x-capture.md) — navigationonly\n");
        Files.writeString(kb.resolve("log.md"), "# Log\n\n## 2026-10-27\n\nlogonlyword entry.\n");

        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(io.kbserver.docs.RepositoryProperties.of(kb.toString()), parser);
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        properties.getEmbeddings().setEnabled(false);
        properties.setMinSectionChars(40);
        ConceptLinks links = new ConceptLinks(repository);
        ConceptRelations relations = new ConceptRelations(repository);
        KnowledgeIndexService index = new KnowledgeIndexService(repository,
                new SectionChunker(parser, properties),
                io.kbserver.index.IndexTestSupport.disabledEmbeddings(properties), links, relations);
        index.rebuild();
        tools = new KnowledgeBaseTools(index, repository, parser, links, relations);
        base = kb.getFileName().toString();
        docPath = base + "/lifecycle.md";
    }

    static String base;

    @Test
    void searchHitsShowTypeStatusAndTrust() {
        String result = tools.searchKnowledgeBase("widgets receiving dock", 5, null, null, null, null);
        assertTrue(result.contains("Capability · draft · unverified"), result);
        String filtered = tools.searchKnowledgeBase("widgets", 5, null, null, "Requirement", null);
        assertTrue(filtered.contains("/x-fr-001.md") && !filtered.contains("/x-capture.md`")
                && !filtered.contains("/x-capture.md#"), "only the requirement is cited:\n" + filtered);
        assertTrue(filtered.contains("Requirement · draft · human-reviewed"), filtered);
        String legacy = tools.searchKnowledgeBase("cancel request", 5, null, "Active", null, null);
        assertTrue(legacy.contains("lifecycle.md"), "Active maps to stable, the legacy doc is Complete:\n" + legacy);
    }

    @Test
    void wholeReadShowsMetadataLinksAndBacklinks() {
        String result = tools.readKnowledgeBase(base + "/x-capture.md", null, null, null);
        assertTrue(result.startsWith("## `" + base + "/x-capture.md`\n\n**Type:** Capability"),
                "metadata comes first, right after the path:\n" + result);
        assertTrue(result.contains("**Type:** Capability"), result);
        assertTrue(result.contains("**Status:** draft"), result);
        assertTrue(result.contains("**Trust:** unverified"), result);
        assertTrue(result.contains("**Maturity:** implemented"), result);
        assertTrue(result.contains("Accepting widgets from suppliers"), result);
        assertFalse(result.contains("generated:") || result.contains("repo:zzyzx") || result.contains("type: Capability"), result);
        assertTrue(result.contains("### Links"), result);
        assertTrue(result.contains("`" + base + "/x-fr-001.md`"), result);
        assertTrue(result.contains("### Cited by"), result);
        assertTrue(result.indexOf("x-fr-001.md", result.indexOf("### Cited by")) > 0, result);
        assertFalse(result.substring(result.indexOf("### Cited by")).contains("index.md"),
                "navigation files are not citations:\n" + result);
    }

    @Test
    void legacyHitsStateTrustTier() {
        String result = tools.searchKnowledgeBase("cancel request PendingCancel", 5, null, null, null, null);
        assertTrue(result.contains("Complete · unverified"), result);
    }

    @Test
    void brokenLinksAreListedNotFatal() {
        String result = tools.readKnowledgeBase(base + "/x-capture.md", null, null, null);
        assertTrue(result.contains("`" + base + "/x-missing.md` (broken)"), result);
    }

    @Test
    void overviewListsConceptsOnly() {
        String result = tools.getKnowledgeBaseOverview(null, null, true);
        assertFalse(result.contains("index.md"), "reserved files are not concepts:\n" + result);
        assertTrue(result.contains("Capability · draft · unverified"), result);
        assertTrue(result.contains("Accepting widgets from suppliers at the receiving dock."), "description as summary:\n" + result);
        // title, tags, updated and the project keys
        assertTrue(result.contains("### Widget Intake — `" + base + "/x-capture.md`"), "title in heading:\n" + result);
        assertTrue(result.contains("Tags: widgets, intake"), result);
        assertTrue(result.contains("Maturity: implemented"), result);
        assertTrue(result.contains("### Count widgets — `" + base + "/x-fr-001.md`"), result);
        assertTrue(result.contains("Id: FR-001 · Priority: must · Implementation: implemented · Capability: /x-capture.md"), result);
        assertTrue(result.contains("Updated: 2026-10-01T00:00:00Z"), result);
        // legacy documents keep a path-only heading
        assertTrue(result.contains("### `" + docPath + "`"), result);
    }

    @Test
    void reservedFilesStayReadable() {
        String result = tools.readKnowledgeBase(base + "/index.md", null, null, null);
        assertTrue(result.contains("navigationonly"), result);
        assertFalse(tools.searchKnowledgeBase("navigationonly", 5, null, null, null, null).contains("index.md"));
        assertTrue(tools.readKnowledgeBase(base + "/log.md", null, null, null).contains("logonlyword"));
        assertFalse(tools.searchKnowledgeBase("logonlyword", 5, null, null, null, null).contains("log.md"));
        assertFalse(tools.getKnowledgeBaseOverview().contains("log.md"));
    }

    @Test
    void toolCallbacksReturnMarkdownNotAJsonString() {
        // What an MCP client receives is the tool callback's result.
        var callbacks = org.springframework.ai.support.ToolCallbacks.from(tools);
        var search = java.util.Arrays.stream(callbacks)
                .filter(c -> c.getToolDefinition().name().equals("searchKnowledgeBase"))
                .findFirst().orElseThrow();
        String result = search.call("{\"query\":\"cancel an order PendingCancel\",\"topK\":2}");
        assertTrue(result.startsWith("## Knowledge base search: \"cancel an order PendingCancel\"\n"), result);
        assertFalse(result.contains("\\n"), "line breaks are real, not escaped:\n" + result);

        for (String name : java.util.List.of("readKnowledgeBase", "getKnowledgeBaseOverview")) {
            var callback = java.util.Arrays.stream(callbacks)
                    .filter(c -> c.getToolDefinition().name().equals(name))
                    .findFirst().orElseThrow();
            String args = name.equals("readKnowledgeBase") ? "{\"path\":\"" + docPath + "\"}" : "{}";
            String text = callback.call(args);
            assertFalse(text.startsWith("\""), name + " returns Markdown, not a JSON string:\n" + text);
            assertTrue(text.contains("\n"), name + " has real line breaks:\n" + text);
        }
    }

    @Test
    void searchHitsShowScoreAndRanks() {
        // Embeddings are off here, so the fused score of the top hit is 1/(60+1) and
        // only the keyword rank exists.
        String result = tools.searchKnowledgeBase("cancel an order PendingCancel", 5, null, null, null, null);
        assertTrue(result.contains(" — score 0.0164 · keyword #1\n"), result);
        assertTrue(result.contains(" · keyword #2\n"), result);
        assertFalse(result.contains("semantic #"), "no semantic ranks without embeddings:\n" + result);
    }

    @Test
    void searchReturnsMarkdownWithCitationsAndHint() {
        String result = tools.searchKnowledgeBase("cancel an order PendingCancel", 5, null, null, null, null);
        assertTrue(result.contains("## Knowledge base search:"));
        assertTrue(result.contains("#cancellation"), "expected a path#anchor citation:\n" + result);
        assertTrue(result.contains("lines "), "expected line ranges:\n" + result);
        assertTrue(result.contains("readKnowledgeBase"), "expected next-action hint");
        assertTrue(result.contains("BM25 keyword only"), "embeddings are disabled in this test");
    }

    @Test
    void searchWithEmptyQueryFailsGracefully() {
        assertTrue(tools.searchKnowledgeBase(" ", 5, null, null, null, null).startsWith("Error:"));
    }

    @Test
    void readSectionByAnchor() {
        String result = tools.readKnowledgeBase(docPath, "cancellation", null, null);
        assertTrue(result.contains("#cancellation`"));
        assertTrue(result.contains("PendingCancel"));
        assertTrue(result.contains("Lines "));
    }

    @Test
    void readSectionByTitleAlsoWorks() {
        String result = tools.readKnowledgeBase(docPath, "Order States", null, null);
        assertTrue(result.contains("PartiallyFilled"));
    }

    @Test
    void unknownAnchorListsAvailableSections() {
        String result = tools.readKnowledgeBase(docPath, "nope-not-here", null, null);
        assertTrue(result.startsWith("Error:"));
        assertTrue(result.contains("#order-states"), "should list available anchors:\n" + result);
        assertTrue(result.contains("#cancellation"));
    }

    @Test
    void wholeDocReadIncludesOutline() {
        String result = tools.readKnowledgeBase(docPath, null, null, null);
        assertTrue(result.contains("# Order Lifecycle"));
        assertTrue(result.contains("Section outline"));
        assertTrue(result.contains("#order-states"));
    }

    @Test
    void unknownPathFailsWithGuidance() {
        String result = tools.readKnowledgeBase("does/not/exist.md", null, null, null);
        assertTrue(result.startsWith("Error:"));
        assertTrue(result.contains("getKnowledgeBaseOverview"));
    }

    @Test
    void overviewListsDocsWithMetadataAndSections() {
        String result = tools.getKnowledgeBaseOverview(null, null, true);
        assertTrue(result.contains("# Knowledge Base Overview"));
        assertTrue(result.contains(docPath));
        assertTrue(result.contains("v2.0"));
        assertTrue(result.contains("Complete"));
        assertTrue(result.contains("`#order-states`"));
        assertTrue(result.contains("BM25 keyword"), "should state search mode when embeddings are off");
    }

    @Test
    void overviewIsCompactByDefault() {
        String result = tools.getKnowledgeBaseOverview();
        // one line per concept: title, path and facets
        assertTrue(result.contains("- Widget Intake — `" + base + "/x-capture.md` · Capability · draft · unverified"), result);
        assertTrue(result.contains("- `" + docPath + "`"), "legacy documents keep a path-only line:\n" + result);
        // no descriptions, tags or section anchors
        assertFalse(result.contains("Accepting widgets from suppliers"), result);
        assertFalse(result.contains("Tags: widgets"), result);
        assertFalse(result.contains("`#order-states`"), result);
        // the categories to filter on, and how to get more
        assertTrue(result.contains("Categories: concepts (1), domain (1)"), result);
        assertTrue(result.contains("detailed=true"), result);
    }

    @Test
    void overviewFiltersByCategory() {
        String result = tools.getKnowledgeBaseOverview(null, "Domain", null);
        assertTrue(result.contains("`" + base + "/domain/relocated.md`"), result);
        assertFalse(result.contains("x-capture.md"), result);
        assertTrue(result.contains("category domain"), result);
    }

    @Test
    void overviewWithUnknownCategoryListsTheKnownOnes() {
        String result = tools.getKnowledgeBaseOverview(null, "nowhere", null);
        assertTrue(result.contains("No documents in category 'nowhere'. Categories: concepts, domain"), result);
    }

    @Test
    void detailedOverviewCanBeFiltered() {
        String result = tools.getKnowledgeBaseOverview(null, "domain", true);
        assertTrue(result.contains("#### Relocated Spec — `" + base + "/domain/relocated.md`"), result);
        assertFalse(result.contains("x-capture.md"), result);
    }

    @Test
    void readKnowledgeBaseReportsMove() {
        String result = tools.readKnowledgeBase("old-folder/relocated.md", null, null, null);
        assertTrue(result.startsWith("> Moved: `old-folder/relocated.md` is now `" + base + "/domain/relocated.md`."), result);
        assertTrue(result.contains("quuxwidget"), result);
        assertTrue(result.contains("## `" + base + "/domain/relocated.md`"), "the current path is shown:\n" + result);
        String section = tools.readKnowledgeBase(base + "/old-folder/relocated.md", "relocated-spec", null, null);
        assertTrue(section.startsWith("> Moved:") && section.contains("quuxwidget"), section);
    }

    @Test
    void searchHidesDeprecatedByDefault() {
        assertFalse(tools.searchKnowledgeBase("zorbleflux storage", 5, null, null, null, null).contains("x-retired.md"),
                "deprecated documents are hidden by default");
        assertTrue(tools.searchKnowledgeBase("zorbleflux storage", 5, null, "deprecated", null, null).contains("x-retired.md"),
                "asking for deprecated finds them");
    }

    @Test
    void categoryFilterUsesTopLevelFolder() {
        String result = tools.searchKnowledgeBase("quuxwidget", 5, "domain", null, null, null);
        assertTrue(result.contains("domain/relocated.md"), result);
    }

    /** Several named knowledge repositories behind one server. */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Repositories {

        KnowledgeBaseTools multi;

        @BeforeAll
        void setUp() throws IOException {
            Path root = Files.createTempDirectory("kb-repositories");
            Path alpha = Files.createDirectories(root.resolve("alpha-dir"));
            Path beta = Files.createDirectories(root.resolve("beta-dir/docs"));
            Path legacy = Files.createDirectories(root.resolve("legacy"));
            Files.writeString(alpha.resolve("gadgets.md"), """
                    ---
                    type: Specification
                    title: "Gadget Assembly"
                    description: "How gadgets are assembled."
                    tags: [gadgets]
                    status: stable
                    ---
                    # Gadget Assembly

                    ## Steps

                    Every gadget is assembled from a sprocket and a flange on the shared trellisbar line.
                    """);
            Files.writeString(beta.resolve("gizmos.md"), """
                    ---
                    type: Specification
                    title: "Gizmo Storage"
                    description: "Where gizmos are kept."
                    tags: [gizmos]
                    status: stable
                    ---
                    # Gizmo Storage

                    ## Shelving

                    Gizmos are stored on the trellisbar shelves next to the cold room, sorted by size.
                    """);
            Files.writeString(legacy.resolve("legacy-page.md"), "# Legacy Page\n\nKept under its old path prefix.\n");

            MarkdownParser parser = new MarkdownParser();
            DocumentRepository repository = new DocumentRepository(RepositoryProperties.of(
                    "alpha=" + alpha, "beta=" + beta,
                    "team-knowledge-base=" + legacy, "ghost=" + root.resolve("does-not-exist")), parser);
            KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
            properties.getEmbeddings().setEnabled(false);
            properties.setMinSectionChars(40);
            ConceptLinks links = new ConceptLinks(repository);
            ConceptRelations relations = new ConceptRelations(repository);
            KnowledgeIndexService index = new KnowledgeIndexService(repository,
                    new SectionChunker(parser, properties),
                    io.kbserver.index.IndexTestSupport.disabledEmbeddings(properties), links, relations);
            index.rebuild();
            multi = new KnowledgeBaseTools(index, repository, parser, links, relations);
        }

        @Test
        void searchSpansRepositoriesAndLabelsHits() {
            String result = multi.searchKnowledgeBase("trellisbar", 10, null, null, null, null, null);
            assertTrue(result.contains("[alpha] `alpha/gadgets.md#steps`"), result);
            assertTrue(result.contains("[beta] `beta/gizmos.md#shelving`"), result);
        }

        @Test
        void overviewGroupsByRepository() {
            String result = multi.getKnowledgeBaseOverview();
            assertTrue(result.contains("## Repository alpha (1 documents)"), result);
            assertTrue(result.contains("## Repository beta (1 documents)"), result);
            assertTrue(result.indexOf("`alpha/gadgets.md`") > result.indexOf("## Repository alpha"), result);
            assertTrue(result.indexOf("`beta/gizmos.md`") > result.indexOf("## Repository beta"), result);
        }

        @Test
        void overviewFiltersByRepository() {
            String result = multi.getKnowledgeBaseOverview("beta", null, null);
            assertTrue(result.contains("## Repository beta (1 documents)"), result);
            assertTrue(result.contains("`beta/gizmos.md`"), result);
            assertFalse(result.contains("Repository alpha"), result);
            assertFalse(result.contains("Repository ghost"), result);
        }

        @Test
        void overviewWithUnknownRepositoryListsTheKnownOnes() {
            String result = multi.getKnowledgeBaseOverview("gamma", null, null);
            assertTrue(result.contains("Unknown repository 'gamma'. Known: alpha, beta, team-knowledge-base, ghost"), result);
        }

        @Test
        void overviewMarksUnavailableRepository() {
            String result = multi.getKnowledgeBaseOverview();
            assertTrue(result.contains("## Repository ghost — unavailable (path not found)"), result);
        }

        @Test
        void directoryNamedRepositoryKeepsLegacyPaths() {
            String result = multi.searchKnowledgeBase("legacy page old path prefix", 5, null, null, null, null, null);
            assertTrue(result.contains("`team-knowledge-base/legacy-page.md"), result);
            String read = multi.readKnowledgeBase("team-knowledge-base/legacy-page.md", null, null, null);
            assertTrue(read.contains("Kept under its old path prefix."), read);
        }

        @Test
        void readShowsRepository() {
            String read = multi.readKnowledgeBase("beta/gizmos.md", null, null, null);
            assertTrue(read.contains("**Repository:** beta"), read);
        }

        @Test
        void repositoryFilterLimitsResults() {
            String result = multi.searchKnowledgeBase("trellisbar", 10, null, null, null, null, "beta");
            assertTrue(result.contains("beta/gizmos.md"), result);
            assertFalse(result.contains("alpha/"), result);
        }

        @Test
        void unknownRepositoryReturnsEmptyResult() {
            String result = multi.searchKnowledgeBase("trellisbar", 10, null, null, null, null, "gamma");
            assertTrue(result.contains("Results: 0"), result);
            assertTrue(result.contains("Unknown repository 'gamma'. Known: alpha, beta, team-knowledge-base, ghost"), result);
            assertFalse(result.contains("gadgets.md"), result);
        }
    }

    /**
     * Answers that must not change for documents without names and relations, and for an overview
     * without a type filter: the expected texts were recorded before relations were added.
     */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Unchanged {

        KnowledgeBaseTools plain;

        @BeforeAll
        void setUp(@TempDir Path root) throws IOException {
            Path dir = Files.createDirectories(root.resolve("plain"));
            Files.createDirectories(dir.resolve("guides"));
            Files.writeString(dir.resolve("guides/sorting.md"), """
                    ---
                    type: Guide
                    title: "Sorting Gadgets"
                    description: "How gadgets are sorted."
                    tags: [gadgets]
                    status: stable
                    version: "1.0"
                    ---
                    # Sorting Gadgets

                    Gadgets are sorted by colour, see [Gadget Sizes](../sizes.md).

                    ## Steps

                    Put every gadget in the tray that matches its colour, then weigh the trays.
                    """);
            Files.writeString(dir.resolve("sizes.md"), """
                    ---
                    type: Specification
                    title: "Gadget Sizes"
                    description: "The sizes gadgets come in."
                    tags: [gadgets]
                    status: draft
                    ---
                    # Gadget Sizes

                    Gadgets come in small, medium and large.
                    """);
            plain = buildTools("plain=" + dir);
        }

        @Test
        void readOfDocumentWithoutRelationsIsUnchanged() {
            assertEquals(EXPECTED_READ, plain.readKnowledgeBase("plain/guides/sorting.md", null, null, null));
        }

        @Test
        void overviewWithoutTypeIsUnchanged() {
            assertEquals(EXPECTED_OVERVIEW, normalise(plain.getKnowledgeBaseOverview(null, null, null)));
            assertEquals(EXPECTED_DETAILED, normalise(plain.getKnowledgeBaseOverview("plain", "guides", true)));
        }

        /** The index time and size differ from run to run and machine to machine. */
        private static String normalise(String overview) {
            return overview.replaceAll("- Indexed at: [^\n]*", "- Indexed at: <time>")
                    .replaceAll("\\(\\d+ KB, ", "(<n> KB, ");
        }

        static final String EXPECTED_READ = """
                ## `plain/guides/sorting.md`

                **Type:** Guide · **Status:** stable · **Trust:** unverified · **Version:** 1.0 · **Tags:** gadgets

                > How gadgets are sorted.

                **Repository:** plain

                # Sorting Gadgets

                Gadgets are sorted by colour, see [Gadget Sizes](../sizes.md).

                ## Steps

                Put every gadget in the tray that matches its colour, then weigh the trays.


                ---
                ### Links
                - `plain/sizes.md`


                ---
                **Section outline** (use `readKnowledgeBase(path, anchor)` to re-read one):
                - `#sorting-gadgets` Sorting Gadgets (line 9)
                  - `#steps` Steps (line 13)
                """;

        static final String EXPECTED_OVERVIEW = """
                # Knowledge Base Overview

                - Repositories: plain
                - Documents: 2 (<n> KB, 5 indexed sections)
                - Search: BM25 keyword (semantic embeddings unavailable)
                - Indexed at: <time>

                ## Repository plain (2 documents)

                Categories: guides (1)

                ### guides

                - Sorting Gadgets — `plain/guides/sorting.md` · Guide · stable · unverified

                ### (root)

                - Gadget Sizes — `plain/sizes.md` · Specification · draft · unverified

                _Compact view. For descriptions, tags and section anchors call again with detailed=true and a repository or category filter, or use searchKnowledgeBase._
                """;

        static final String EXPECTED_DETAILED = """
                # Knowledge Base Overview

                - Repositories: plain
                - Documents: 1 matching the filter; whole index: (<n> KB, 5 indexed sections)
                - Search: BM25 keyword (semantic embeddings unavailable)
                - Indexed at: <time>
                - Filter: repository plain, category guides

                ## Repository plain (1 documents)

                ### guides

                #### Sorting Gadgets — `plain/guides/sorting.md`
                _Guide · stable · unverified · v1.0 · guides · 0 KB_
                Tags: gadgets
                How gadgets are sorted.
                Sections: `#steps`

                """;
    }

    /** Names and typed relations from front matter, and the overview's type filter. */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Relations {

        KnowledgeBaseTools rel;

        @BeforeAll
        void setUp(@TempDir Path root) throws IOException {
            Path dir = Files.createDirectories(root.resolve("rel"));
            Files.createDirectories(dir.resolve("things"));
            Files.createDirectories(dir.resolve("guides"));
            Files.writeString(dir.resolve("things/hub.md"), """
                    ---
                    type: Specification
                    title: "Hub"
                    description: "The thing in the middle."
                    status: stable
                    id: hub
                    names: [Hub, Central]
                    relations:
                      dependsOn: [leaf, missing-thing]
                    ---
                    # Hub

                    The hub connects every [leaf](leaf.md) to the others.

                    ## Wiring

                    Each leaf is wired to the hub with two strands of plorbwire, never more.
                    """);
            Files.writeString(dir.resolve("things/leaf.md"), """
                    ---
                    type: Specification
                    title: "Leaf"
                    status: stable
                    id: leaf
                    ---
                    # Leaf

                    A leaf hangs off the hub.
                    """);
            Files.writeString(dir.resolve("guides/using-hub.md"), """
                    ---
                    type: Guide
                    title: "Using the Hub"
                    status: stable
                    relations:
                      explains: [central]
                    ---
                    # Using the Hub

                    Plug the leaf in, then wait for the light.
                    """);
            Files.writeString(dir.resolve("broken.md"), """
                    ---
                    type: Guide
                    title: "Broken Relations"
                    status: stable
                    names: { not: a-list }
                    relations: 42 strands
                    ---
                    # Broken Relations

                    The flurbish valve is described here all the same.
                    """);
            rel = buildTools("rel=" + dir);
        }

        @Test
        void wholeDocumentShowsNamesAndRelations() {
            String result = rel.readKnowledgeBase("rel/things/hub.md", null, null, null);
            assertTrue(result.contains("**Repository:** rel\n\n**Names:** Hub, Central\n\n# Hub"), result);
            assertTrue(result.contains("""


                    ---
                    ### Relations
                    - dependsOn → `rel/things/leaf.md`
                    - dependsOn → missing-thing (unresolved)
                    - explains ← `rel/guides/using-hub.md`
                    Use `getRelatedKnowledge(entity)` to filter them or to walk further.
                    """), result);
            assertTrue(result.indexOf("### Links") < result.indexOf("### Relations")
                    && result.indexOf("### Relations") < result.indexOf("**Section outline**"),
                    "links, then relations, then the outline:\n" + result);

            // incoming only, and found without the repository prefix
            String leaf = rel.readKnowledgeBase("things/leaf.md", null, null, null);
            assertTrue(leaf.contains("### Relations\n- dependsOn ← `rel/things/hub.md`\n"), leaf);
            assertFalse(leaf.contains("**Names:**"), leaf);
        }

        @Test
        void sectionAndPartialReadsCarryNoRelationsBlock() {
            String section = rel.readKnowledgeBase("rel/things/hub.md", "wiring", null, null);
            assertFalse(section.contains("### Relations") || section.contains("**Names:**"), section);
            String firstPart = rel.readKnowledgeBase("rel/things/hub.md", null, 0, 20);
            assertTrue(firstPart.contains("**Names:** Hub, Central"), firstPart);
            assertFalse(firstPart.contains("### Relations"), firstPart);
            String laterPart = rel.readKnowledgeBase("rel/things/hub.md", null, 20, 20);
            assertFalse(laterPart.contains("**Names:**") || laterPart.contains("### Relations"), laterPart);
        }

        @Test
        void documentWithMalformedRelationsIsStillServed() {
            String read = rel.readKnowledgeBase("rel/broken.md", null, null, null);
            assertTrue(read.contains("**Type:** Guide") && read.contains("The flurbish valve is described here"), read);
            assertFalse(read.contains("### Relations") || read.contains("**Names:**"), read);
            String found = rel.searchKnowledgeBase("flurbish valve", 5, null, null, null, null);
            assertTrue(found.contains("`rel/broken.md"), found);
        }

        @Test
        void overviewFiltersByType() {
            String result = rel.getKnowledgeBaseOverview(null, null, null, "guide");
            assertTrue(result.contains("`rel/guides/using-hub.md`") && result.contains("`rel/broken.md`"), result);
            assertFalse(result.contains("hub.md` · Specification") || result.contains("leaf.md"), result);
            assertTrue(result.contains("- Documents: 2 matching the filter; whole index:"), result);
            assertTrue(result.contains("- Filter: type guide\n"), result);
            assertTrue(result.contains("## Repository rel (2 documents)"), result);

            String both = rel.getKnowledgeBaseOverview("rel", "guides", true, " Guide ");
            assertTrue(both.contains("`rel/guides/using-hub.md`") && !both.contains("broken.md"), both);
            assertTrue(both.contains("- Filter: repository rel, category guides, type Guide\n"), both);
        }

        @Test
        void overviewWithUnknownTypeListsKnownTypes() {
            String result = rel.getKnowledgeBaseOverview(null, null, null, "Runbook");
            assertEquals("# Knowledge Base Overview\n\nNo documents of type 'Runbook'. Types: Guide, Specification\n", result);
            String inCategory = rel.getKnowledgeBaseOverview(null, "things", null, "Guide");
            assertTrue(inCategory.contains("No documents of type 'Guide'. Types: Specification\n"), inCategory);
        }

        @Test
        void overviewWithBlankTypeIsTheUnfilteredOverview() {
            String plain = rel.getKnowledgeBaseOverview(null, null, null).replaceAll("- Indexed at: [^\n]*", "");
            String blank = rel.getKnowledgeBaseOverview(null, null, null, " ").replaceAll("- Indexed at: [^\n]*", "");
            assertEquals(plain, blank);
            assertFalse(plain.contains("- Filter:"), plain);
        }
    }

    /** Tools over the given repositories ("name=dir" or a directory), BM25 only. */
    static KnowledgeBaseTools buildTools(String... repositories) {
        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(RepositoryProperties.of(repositories), parser);
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        properties.getEmbeddings().setEnabled(false);
        properties.setMinSectionChars(40);
        ConceptLinks links = new ConceptLinks(repository);
        ConceptRelations relations = new ConceptRelations(repository);
        KnowledgeIndexService index = new KnowledgeIndexService(repository,
                new SectionChunker(parser, properties),
                io.kbserver.index.IndexTestSupport.disabledEmbeddings(properties), links, relations);
        index.rebuild();
        return new KnowledgeBaseTools(index, repository, parser, links, relations);
    }
}
