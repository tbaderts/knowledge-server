package io.kbserver.kb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.kbserver.api.KnowledgeApiController;
import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RelationProperties;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.IndexTestSupport;
import io.kbserver.index.KnowledgeIndexProperties;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.index.SectionChunker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Front matter keys named in {@code knowledge.relations.keys} are relations for every consumer. */
class RelationKeysTest {

    private static final String A = "rk/items/a.md";
    private static final String CAP = "rk/cap.md";

    @TempDir
    Path root;

    private Path dir;

    /** The tools and the REST controller over the same documents, with the given keys configured. */
    private record Server(ConceptRelations relations, RelatedKnowledgeTool related, KnowledgeBaseTools tools,
                          KnowledgeApiController api) {}

    @BeforeEach
    void writeDocuments() throws IOException {
        dir = Files.createDirectories(root.resolve("rk"));
        Files.createDirectories(dir.resolve("items"));
        Files.writeString(dir.resolve("cap.md"), """
                ---
                type: Group
                title: "Cap"
                id: cap-id
                ---
                # Cap

                The group that several items belong to, described in a sentence of its own.
                """);
        Files.writeString(dir.resolve("items/a.md"), """
                ---
                type: Item
                title: "Item A"
                capability: "/cap.md"
                actors: [/x.md, y-id]
                ---
                # Item A

                Item A is the only document that talks about the quorvex setting and its limits.
                """);
        Files.writeString(dir.resolve("x.md"), """
                ---
                type: Party
                title: "X"
                ---
                # X

                The first party, which takes part in item A and in nothing else so far.
                """);
        Files.writeString(dir.resolve("y.md"), """
                ---
                type: Party
                title: "Y"
                id: y-id
                ---
                # Y

                The second party, known by its id, which takes part in item A as well.
                """);
        Files.writeString(dir.resolve("items/odd.md"), """
                ---
                type: Item
                title: "Odd"
                capability: "nowhere"
                actors: { not: a-reference }
                relations:
                  uses: [/x.md]
                ---
                # Odd

                An item whose capability names nothing and whose actors are not a list of references.
                """);
    }

    private Server server(String... keys) {
        return serverOver("rk=" + dir, keys);
    }

    private static Server serverOver(String repositorySpec, String... keys) {
        MarkdownParser parser = new MarkdownParser();
        DocumentRepository repository = new DocumentRepository(RepositoryProperties.of(repositorySpec), parser);
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        properties.getEmbeddings().setEnabled(false);
        properties.setMinSectionChars(40);
        ConceptLinks links = new ConceptLinks(repository);
        ConceptRelations relations = new ConceptRelations(repository, new RelationProperties(List.of(keys)));
        KnowledgeIndexService index = new KnowledgeIndexService(repository, new SectionChunker(parser, properties),
                IndexTestSupport.disabledEmbeddings(properties), links, relations);
        index.rebuild();
        return new Server(relations, new RelatedKnowledgeTool(relations),
                new KnowledgeBaseTools(index, repository, parser, links, relations),
                new KnowledgeApiController(repository, parser, index, links, relations));
    }

    @Test
    void aConfiguredKeyIsARelation() {
        Server server = server("capability");
        assertThat(server.related().getRelatedKnowledge(A, null, null, null, null))
                .contains("#### capability\n- `rk/cap.md`")
                .doesNotContain("#### actors");
        assertThat(server.related().getRelatedKnowledge(CAP, null, "incoming", null, null))
                .contains("#### capability\n- `rk/items/a.md`");
        // also in the whole-document read
        assertThat(server.tools().readKnowledgeBase(A, null, null, null))
                .contains("### Relations").contains("capability").contains("`rk/cap.md`");
    }

    @Test
    void aListValueGivesOneRelationPerTarget() {
        Server server = server("capability", "actors");
        assertThat(server.relations().outgoing(A))
                .extracting(ConceptRelations.Relation::name, ConceptRelations.Relation::target)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("capability", "rk/cap.md"),
                        org.assertj.core.groups.Tuple.tuple("actors", "rk/x.md"),
                        org.assertj.core.groups.Tuple.tuple("actors", "rk/y.md"));
        assertThat(server.related().getRelatedKnowledge(A, "actors", null, null, null))
                .contains("#### actors\n- `rk/x.md`").contains("- `rk/y.md`");
    }

    @Test
    void withoutConfigurationTheKeysAreNotRelations() {
        Server server = server();
        assertThat(server.relations().outgoing(A)).isEmpty();
        assertThat(server.relations().incoming(CAP)).isEmpty();
        assertThat(server.related().getRelatedKnowledge(A, null, null, null, null))
                .doesNotContain("#### capability", "#### actors", "rk/cap.md");
        assertThat(server.tools().readKnowledgeBase(A, null, null, null)).doesNotContain("### Relations");
        // a declared relations block is read as before
        assertThat(server.relations().outgoing("rk/items/odd.md"))
                .extracting(ConceptRelations.Relation::name, ConceptRelations.Relation::target)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("uses", "rk/x.md"));
    }

    @Test
    void unresolvedAndUnusableValuesGiveNoError() {
        Server server = server("capability", "actors");
        String odd = server.related().getRelatedKnowledge("rk/items/odd.md", null, null, null, null);
        assertThat(odd)
                .contains("#### uses\n- `rk/x.md`")
                .contains("#### capability\n- `nowhere` (unresolved")
                .doesNotContain("#### actors", "Error:", "a-reference");
        assertThat(server.relations().outgoing("rk/items/odd.md")).hasSize(2);
    }

    @Test
    void scopedSearchAndRestSeeTheRelation() {
        Server server = server("capability");
        String scoped = server.tools().searchKnowledgeBase("quorvex", 5, null, null, null, null, null, CAP, null);
        assertThat(scoped)
                .contains("Scope: `rk/cap.md` and its related documents (depth 1): 2 documents in scope")
                .contains("`rk/items/a.md");

        // over HTTP, as kb-explorer asks
        WebTestClient http = WebTestClient.bindToController(server.api()).build();
        http.get().uri(b -> b.path("/api/kb/documents/relations").queryParam("path", A).build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.outgoing.length()").isEqualTo(1)
                .jsonPath("$.outgoing[0].relation").isEqualTo("capability")
                .jsonPath("$.outgoing[0].target").isEqualTo("rk/cap.md")
                .jsonPath("$.outgoing[0].title").isEqualTo("Cap");
        http.get().uri(b -> b.path("/api/kb/documents/relations").queryParam("path", CAP).build())
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.incoming.length()").isEqualTo(1)
                .jsonPath("$.incoming[0].relation").isEqualTo("capability")
                .jsonPath("$.incoming[0].source").isEqualTo(A);

        // without the key the same search has nothing but the group itself to look at
        String unscoped = server().tools().searchKnowledgeBase("quorvex", 5, null, null, null, null, null, CAP, null);
        assertThat(unscoped).contains("Scope: `rk/cap.md` only").doesNotContain("`rk/items/a.md");
    }

    /**
     * Without configured keys the answers for the sample repository are what they were before
     * configured keys existed: the expected texts under {@code relation-keys-baseline/} were
     * recorded from the relation graph code as it was before this feature.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "related|sample/concepts/late-fees.md",
            "related|sample/concepts/loan-lifecycle.md",
            "related|sample/concepts/catalogue.md",
            "read|sample/concepts/late-fees.md",
            "read|sample/guides/renewals.md",
            "read|sample/decisions/ADR-001-event-log-for-loans.md"
    })
    void sampleAnswersAreUnchangedWithoutConfiguration(String call) throws IOException {
        Server sample = serverOver("sample=../examples/sample-knowledge");
        String kind = call.substring(0, call.indexOf('|'));
        String path = call.substring(call.indexOf('|') + 1);
        String actual = (kind.equals("related")
                ? sample.related().getRelatedKnowledge(path, null, null, null, 2)
                : sample.tools().readKnowledgeBase(path, null, null, null)).replace("\r\n", "\n");
        String name = kind + "-" + path.substring(path.lastIndexOf('/') + 1).replace(".md", "") + ".txt";
        Path recorded = Files.createDirectories(Path.of("build", "relation-keys-actual")).resolve(name);
        Files.writeString(recorded, actual);

        Path baseline = Path.of("src", "test", "resources", "relation-keys-baseline", name);
        assertThat(baseline).as("baseline recorded from the code before configured keys").exists();
        assertThat(actual).isEqualTo(Files.readString(baseline).replace("\r\n", "\n"));
    }
}
