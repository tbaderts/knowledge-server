package io.kbserver.kb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.IndexTestSupport;
import io.kbserver.index.KnowledgeIndexProperties;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.index.SectionChunker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RelatedKnowledgeToolTest {

    private static final String A = "alpha/things/a.md";
    private static final String B = "alpha/things/b.md";

    @TempDir
    Path root;

    private RelatedKnowledgeTool tool;
    private KnowledgeIndexService index;

    @BeforeEach
    void setUp() throws IOException {
        Path alpha = Files.createDirectories(root.resolve("alpha"));
        Path beta = Files.createDirectories(root.resolve("beta"));
        Files.createDirectories(alpha.resolve("things"));
        Files.createDirectories(alpha.resolve("runbooks"));
        Files.createDirectories(alpha.resolve("services"));

        // A -> B -> C -> A is a cycle of 'dependsOn'
        Files.writeString(alpha.resolve("things/a.md"), """
                ---
                type: Thing
                title: "Thing A"
                status: draft
                id: a-id
                relations:
                  dependsOn: [b-id]
                  zzRelates: [b-id]
                  broken: [nope-target]
                ---
                # Thing A
                """);
        Files.writeString(alpha.resolve("things/b.md"), """
                ---
                type: Thing
                title: "Thing B"
                status: draft
                id: b-id
                names: [B Short, shared]
                relations:
                  dependsOn: [c-id]
                ---
                # Thing B
                """);
        Files.writeString(alpha.resolve("things/c.md"), """
                ---
                type: Thing
                title: "Thing C"
                id: c-id
                relations:
                  dependsOn: [a-id]
                ---
                # Thing C
                """);
        Files.writeString(alpha.resolve("runbooks/restart-b.md"), """
                ---
                type: Runbook
                title: "Restart B"
                relations:
                  appliesTo: [b short]
                ---
                # Restart B
                """);
        Files.writeString(alpha.resolve("services/front.md"), """
                ---
                type: Service
                title: "Front"
                relations:
                  dependsOn: [alpha/things/b.md]
                ---
                # Front
                """);
        Files.writeString(alpha.resolve("lonely.md"), "# Lonely\n\nNothing relates to this.\n");
        Files.writeString(beta.resolve("other.md"), """
                ---
                type: Thing
                title: "Other"
                names: [shared]
                ---
                # Other
                """);

        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(
                RepositoryProperties.of("alpha=" + alpha, "beta=" + beta), parser);
        ConceptRelations relations = new ConceptRelations(repository);
        KnowledgeIndexProperties properties = IndexTestSupport.bm25OnlyProperties();
        index = new KnowledgeIndexService(repository, new SectionChunker(parser, properties),
                IndexTestSupport.disabledEmbeddings(properties), new ConceptLinks(repository), relations);
        index.rebuild();
        tool = new RelatedKnowledgeTool(relations);
    }

    @Test
    void listsOutgoingAndIncomingRelations() {
        assertThat(tool.getRelatedKnowledge(A, null, null, null, null)).isEqualTo("""
                ## Related knowledge: `alpha/things/a.md`
                Thing A · Thing · draft · Id: a-id

                ### Outgoing
                #### dependsOn
                - `alpha/things/b.md` — Thing B · Thing · draft
                #### zzRelates
                - `alpha/things/b.md` — Thing B · Thing · draft
                #### broken
                - `nope-target` (unresolved: no single document has this path, id or name)

                ### Incoming
                #### dependsOn
                - `alpha/things/c.md` — Thing C · Thing · stable

                To read a document in full: `readKnowledgeBase(path)`.
                """);

        String b = tool.getRelatedKnowledge(B, null, null, null, null);
        assertThat(b).contains("Thing B · Thing · draft · Id: b-id · Names: B Short, shared");
        assertThat(section(b, "### Incoming")).contains("""
                #### appliesTo
                - `alpha/runbooks/restart-b.md` — Restart B · Runbook · stable
                #### dependsOn
                - `alpha/services/front.md` — Front · Service · stable
                - `alpha/things/a.md` — Thing A · Thing · draft
                """);
    }

    @Test
    void entityByPathIdOrNameGivesSameAnswer() {
        String byPath = tool.getRelatedKnowledge(B, null, null, null, null);
        assertThat(byPath).contains("#### appliesTo");
        assertThat(tool.getRelatedKnowledge("b-id", null, null, null, null)).isEqualTo(byPath);
        assertThat(tool.getRelatedKnowledge("B Short", null, null, null, null)).isEqualTo(byPath);
        assertThat(tool.getRelatedKnowledge("  B-ID ", "", " ", "", 0)).isEqualTo(byPath);
    }

    @Test
    void filtersByRelationTypeAndDirection() {
        String byRelation = tool.getRelatedKnowledge(B, "appliesTo", null, null, null);
        assertThat(byRelation).contains("`alpha/runbooks/restart-b.md`")
                .doesNotContain("front.md", "things/a.md", "things/c.md", "### Outgoing");

        String byType = tool.getRelatedKnowledge(B, null, null, "runbook", null);
        assertThat(byType).contains("`alpha/runbooks/restart-b.md`")
                .doesNotContain("front.md", "things/a.md", "things/c.md");

        String outgoing = tool.getRelatedKnowledge(B, null, "outgoing", null, null);
        assertThat(outgoing).contains("### Outgoing", "`alpha/things/c.md`")
                .doesNotContain("### Incoming", "restart-b.md", "front.md");

        String incoming = tool.getRelatedKnowledge(B, null, "INCOMING", null, null);
        assertThat(incoming).contains("### Incoming", "restart-b.md").doesNotContain("### Outgoing");

        // a type filter leaves unresolved targets out: they have no type
        assertThat(tool.getRelatedKnowledge(A, null, "outgoing", "Thing", null))
                .contains("`alpha/things/b.md`").doesNotContain("nope-target");
    }

    @Test
    void filterMatchingNothingListsRelationNames() {
        String result = tool.getRelatedKnowledge(B, "ownedBy", "incoming", "Runbook", null);
        assertThat(result).contains(
                "No related documents match the filter (relation=ownedBy, direction=incoming, type=Runbook).",
                "Relations of this document: outgoing dependsOn (1), incoming appliesTo (1), incoming dependsOn (2)");
        assertThat(result).doesNotContain("###");

        assertThat(tool.getRelatedKnowledge("alpha/lonely.md", null, null, null, null))
                .contains("## Related knowledge: `alpha/lonely.md`",
                        "No relations declared for or pointing at this document.");
    }

    @Test
    void depthFollowsRelationsAndIsCapped() {
        String two = tool.getRelatedKnowledge(A, "dependsOn", "outgoing", null, 2);
        assertThat(two).contains("""
                ### Outgoing
                #### dependsOn
                - `alpha/things/b.md` — Thing B · Thing · draft
                - `alpha/things/c.md` — Thing C · Thing · stable · distance 2 via `alpha/things/b.md`

                """);
        assertThat(occurrences(two, "`alpha/things/b.md` —")).isEqualTo(1);
        assertThat(occurrences(two, "`alpha/things/c.md` —")).isEqualTo(1);
        assertThat(two).doesNotContain("depth limited");

        String one = tool.getRelatedKnowledge(A, "dependsOn", "outgoing", null, null);
        assertThat(one).contains("`alpha/things/b.md` —").doesNotContain("`alpha/things/c.md`");

        // the cycle closes at depth 3; a larger depth is answered as 3 and says so
        String nine = tool.getRelatedKnowledge(A, "dependsOn", "outgoing", null, 9);
        assertThat(nine).contains("_depth limited to 3 (the maximum)._");
        assertThat(nine.replace("_depth limited to 3 (the maximum)._\n\n", ""))
                .isEqualTo(tool.getRelatedKnowledge(A, "dependsOn", "outgoing", null, 3));
        assertThat(occurrences(nine, "- `")).isEqualTo(2);
    }

    @Test
    void unresolvedTargetIsListedAndOtherRelationsStay() {
        String result = tool.getRelatedKnowledge(A, null, "outgoing", null, null);
        assertThat(result).contains("- `nope-target` (unresolved: no single document has this path, id or name)",
                "#### dependsOn\n- `alpha/things/b.md`");
    }

    @Test
    void unknownEntityIsAToolError() {
        assertThat(tool.getRelatedKnowledge("nope", null, null, null, null)).isEqualTo("""
                Error: no document with path, id or name 'nope'.
                Use getKnowledgeBaseOverview() to list the documents.""");
        assertThat(tool.getRelatedKnowledge("../../etc/passwd", null, null, null, null))
                .startsWith("Error: no document with path, id or name '../../etc/passwd'.");
        assertThat(tool.getRelatedKnowledge(" ", null, null, null, null))
                .isEqualTo("Error: entity must be provided (a document path, id or name).");
        assertThat(tool.getRelatedKnowledge(null, null, null, null, null)).startsWith("Error: entity must be provided");
        assertThat(tool.getRelatedKnowledge(A, null, "sideways", null, null))
                .isEqualTo("Error: direction must be 'outgoing', 'incoming' or 'both'.");
    }

    @Test
    void ambiguousNameListsCandidates() {
        assertThat(tool.getRelatedKnowledge("Shared", null, null, null, null)).isEqualTo("""
                'Shared' matches several documents. Call getRelatedKnowledge again with one of these paths:
                - `alpha/things/b.md` — Thing B · Thing · draft
                - `beta/other.md` — Other · Thing · stable
                """);
    }

    @Test
    void arbitraryRelationNameIsListed() {
        String result = tool.getRelatedKnowledge(A, "zzrelates", null, null, null);
        assertThat(result).contains("#### zzRelates\n- `alpha/things/b.md`").doesNotContain("#### dependsOn");
        assertThat(tool.getRelatedKnowledge(B, null, "incoming", null, null)).contains("#### zzRelates\n- `alpha/things/a.md`");
    }

    @Test
    void indexRebuildPicksUpChangedRelations() throws IOException {
        assertThat(tool.getRelatedKnowledge("alpha/lonely.md", null, null, null, null)).contains("No relations declared");
        Files.writeString(root.resolve("alpha/lonely.md"), "---\nrelations: { uses: [a-id] }\n---\n# Lonely\n");
        index.rebuild();
        assertThat(tool.getRelatedKnowledge("alpha/lonely.md", null, null, null, null))
                .contains("#### uses\n- `alpha/things/a.md`");
    }

    private static String section(String markdown, String heading) {
        int start = markdown.indexOf(heading);
        return start < 0 ? "" : markdown.substring(start);
    }

    private static int occurrences(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }
}
