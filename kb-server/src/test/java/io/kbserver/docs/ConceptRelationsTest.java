package io.kbserver.docs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.kbserver.docs.ConceptRelations.Direction;
import io.kbserver.docs.ConceptRelations.Entity;
import io.kbserver.docs.ConceptRelations.Lookup;
import io.kbserver.docs.ConceptRelations.Related;
import io.kbserver.docs.ConceptRelations.Relation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConceptRelationsTest {

    private static final String A = "alpha/things/a.md";
    private static final String B = "alpha/things/b.md";
    private static final String C = "alpha/things/c.md";

    @TempDir
    Path root;

    private ConceptRelations relations;

    @BeforeEach
    void setUp() throws IOException {
        Path alpha = Files.createDirectories(root.resolve("alpha"));
        Path beta = Files.createDirectories(root.resolve("beta"));
        Files.createDirectories(alpha.resolve("things"));
        Files.createDirectories(alpha.resolve("notes"));

        // A -> B -> C -> A is a cycle of 'dependsOn'
        Files.writeString(alpha.resolve("things/a.md"), """
                ---
                type: Thing
                title: "Thing A"
                status: draft
                id: a-id
                names: [A Short]
                relations:
                  dependsOn: [b-id]
                  zzRelates: b-id
                  broken: [nope-target, b-id]
                  selfish: [a-id]
                  nested: { not: allowed }
                ---
                # Thing A
                """);
        Files.writeString(alpha.resolve("things/b.md"), """
                ---
                type: Thing
                title: "Thing B"
                id: b-id
                names: [B Short, shared]
                relations:
                  dependsOn: [c]
                ---
                # Thing B
                """);
        Files.writeString(alpha.resolve("things/c.md"), """
                ---
                type: Thing
                title: "Thing C"
                id: c
                relations:
                  dependsOn: [a-id]
                ---
                # Thing C
                """);
        // Three notes name B by name (other case), by document-relative path and by other path forms
        Files.writeString(alpha.resolve("notes/by-name.md"), """
                ---
                type: Note
                title: "By Name"
                relations:
                  appliesTo: [b short]
                ---
                # By name
                """);
        Files.writeString(alpha.resolve("notes/by-relative-path.md"), """
                ---
                type: Note
                relations:
                  appliesTo: ../things/b.md
                ---
                # By relative path
                """);
        Files.writeString(alpha.resolve("notes/by-other-paths.md"), """
                ---
                type: Note
                relations:
                  appliesTo: [/things/b.md, alpha/things/b, "..\\\\things\\\\b.md", "../../../etc/passwd"]
                ---
                # By other paths
                """);
        // 'c' is both the file next to this note and the id of Thing C in another folder
        Files.writeString(alpha.resolve("notes/c.md"), "# The note called c\n");
        Files.writeString(alpha.resolve("notes/by-bare-word.md"), """
                ---
                type: Note
                relations:
                  uses: [c, c-missing]
                  about: [a-id]
                ---
                # By bare word
                """);
        Files.writeString(alpha.resolve("malformed.md"), """
                ---
                type: Note
                title: "Malformed"
                names: { not: a-list }
                relations: just some text
                ---
                # Malformed

                Still a document.
                """);
        Files.writeString(alpha.resolve("plain.md"), "# Plain\n\nNo front matter at all.\n");
        Files.writeString(alpha.resolve("index.md"), """
                ---
                relations:
                  appliesTo: [b-id]
                ---
                # Index
                """);

        // beta has its own 'c' and its own 'shared'
        Files.writeString(beta.resolve("other.md"), """
                ---
                type: Thing
                title: "Other"
                id: c
                names: shared
                relations:
                  uses: [b-id]
                ---
                # Other
                """);
        Files.writeString(beta.resolve("two.md"), """
                ---
                type: Note
                relations:
                  uses: [c, shared]
                ---
                # Two
                """);
        Files.writeString(beta.resolve("crlf.md"),
                "---\r\ntype: Note\r\nrelations:\r\n  uses: [b-id]\r\n---\r\n# CRLF\r\n");

        DocumentRepository repository = new DocumentRepository(
                RepositoryProperties.of("alpha=" + alpha, "beta=" + beta), new MarkdownParser());
        relations = new ConceptRelations(repository);
    }

    @Test
    void buildsOutgoingAndIncoming() {
        assertThat(relations.outgoing(A))
                .extracting(Relation::name, Relation::target, Relation::targetText)
                .containsExactly(
                        tuple("dependsOn", B, "b-id"),
                        tuple("zzRelates", B, "b-id"),
                        tuple("broken", null, "nope-target"),
                        tuple("broken", B, "b-id"));
        assertThat(relations.incoming(B))
                .extracting(Relation::name, Relation::source)
                .containsExactly(
                        tuple("appliesTo", "alpha/notes/by-name.md"),
                        tuple("appliesTo", "alpha/notes/by-other-paths.md"),
                        tuple("appliesTo", "alpha/notes/by-relative-path.md"),
                        tuple("broken", A),
                        tuple("dependsOn", A),
                        tuple("uses", "beta/crlf.md"),
                        tuple("uses", "beta/other.md"),
                        tuple("zzRelates", A));
        Entity b = relations.entity(B).orElseThrow();
        assertThat(b.id()).isEqualTo("b-id");
        assertThat(b.names()).containsExactly("B Short", "shared");
        assertThat(b.title()).isEqualTo("Thing B");
        assertThat(b.type()).isEqualTo("Thing");
        assertThat(b.repository()).isEqualTo("alpha");
    }

    @Test
    void resolvesTargetsByPathIdAndName() {
        // by name in another case, by a path relative to the document, by id
        assertThat(relations.outgoing("alpha/notes/by-name.md")).extracting(Relation::target).containsExactly(B);
        assertThat(relations.outgoing("alpha/notes/by-relative-path.md")).extracting(Relation::target).containsExactly(B);
        assertThat(relations.outgoing(A).getFirst().target()).isEqualTo(B);
        // root-relative, portable without .md and backslashes are the same target, kept once;
        // a path leaving the repositories matches nothing
        assertThat(relations.outgoing("alpha/notes/by-other-paths.md"))
                .extracting(Relation::target, Relation::targetText)
                .containsExactly(tuple(B, "/things/b.md"), tuple(null, "../../../etc/passwd"));
    }

    @Test
    void sameRepositoryWinsWhenAnIdOrNameIsAmbiguous() {
        // 'c' is an id in alpha and in beta; 'shared' is a name in both
        assertThat(relations.outgoing(B)).extracting(Relation::target).containsExactly(C);
        assertThat(relations.outgoing("beta/two.md")).extracting(Relation::target)
                .containsExactly("beta/other.md");
        // across repositories when the own repository has no match
        assertThat(relations.outgoing("beta/other.md")).extracting(Relation::target).containsExactly(B);
    }

    @Test
    void aPathNextToTheDocumentWinsOverAnIdElsewhere() {
        // paths are tried before ids: 'c' is the sibling file, not the document with id 'c'
        assertThat(relations.outgoing("alpha/notes/by-bare-word.md"))
                .extracting(Relation::name, Relation::target, Relation::targetText)
                .containsExactly(
                        tuple("uses", "alpha/notes/c.md", "c"),
                        tuple("uses", null, "c-missing"),
                        tuple("about", A, "a-id"));
    }

    @Test
    void pathInAnotherCaseFindsTheDocumentWhereTheFileSystemIgnoresCase() {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(root.resolve("alpha/Things/B.md")),
                "this file system distinguishes case");
        assertThat(relations.lookup("alpha/Things/B.md").entity().path()).isEqualTo(B);
        assertThat(relations.outgoing("alpha/Things/B.md")).extracting(Relation::target).containsExactly(C);
        assertThat(relations.entity("Things/B.md")).isPresent();
    }

    @Test
    void keepsUnresolvedTargetsAndIgnoresMalformedRelations() {
        Relation broken = relations.outgoing(A).get(2);
        assertThat(broken.resolved()).isFalse();
        assertThat(broken.targetText()).isEqualTo("nope-target");
        // a relation to the document itself and a mapping as value are dropped
        assertThat(relations.outgoing(A)).extracting(Relation::name).doesNotContain("selfish", "nested");

        assertThat(relations.outgoing("alpha/malformed.md")).isEmpty();
        Entity malformed = relations.entity("alpha/malformed.md").orElseThrow();
        assertThat(malformed.names()).isEmpty();
        assertThat(malformed.title()).isEqualTo("Malformed");
        // documents without front matter are entities too; navigation files declare nothing
        assertThat(relations.entity("alpha/plain.md")).isPresent();
        assertThat(relations.entity("alpha/index.md")).isEmpty();
        assertThat(relations.incoming(B)).extracting(Relation::source).doesNotContain("alpha/index.md");
    }

    @Test
    void readsFrontMatterWithWindowsLineEndings() {
        assertThat(relations.outgoing("beta/crlf.md")).extracting(Relation::name, Relation::target)
                .containsExactly(tuple("uses", B));
    }

    @Test
    void looksEntitiesUpByPathIdAndName() {
        assertThat(relations.lookup(B).entity().path()).isEqualTo(B);
        assertThat(relations.lookup("alpha/things/b").entity().path()).isEqualTo(B);
        assertThat(relations.lookup("things/b.md").entity().path()).isEqualTo(B);
        assertThat(relations.lookup("B-ID").entity().path()).isEqualTo(B);
        assertThat(relations.lookup(" b short ").entity().path()).isEqualTo(B);
    }

    @Test
    void lookupReportsUnknownAndAmbiguousReferences() {
        Lookup unknown = relations.lookup("nope");
        assertThat(unknown.entity()).isNull();
        assertThat(unknown.candidates()).isEmpty();

        Lookup shared = relations.lookup("shared");
        assertThat(shared.entity()).isNull();
        assertThat(shared.candidates()).extracting(Entity::path).containsExactly(B, "beta/other.md");

        Lookup sameId = relations.lookup("c");
        assertThat(sameId.entity()).isNull();
        assertThat(sameId.candidates()).extracting(Entity::path).containsExactly(C, "beta/other.md");

        // paths that leave the repositories, and characters no file name has, are simply unknown
        assertThat(relations.lookup("../../etc/passwd").entity()).isNull();
        assertThat(relations.lookup("what? <this>: *").entity()).isNull();
        assertThat(relations.lookup("alpha/index.md").entity()).isNull();
    }

    @Test
    void walkStopsOnCyclesAndListsEachDocumentOnce() {
        List<Related> one = relations.walk(A, Direction.OUTGOING, "dependsOn", 1);
        assertThat(one).extracting(r -> r.entity().path(), Related::distance, Related::via)
                .containsExactly(tuple(B, 1, null));

        List<Related> two = relations.walk(A, Direction.OUTGOING, "DEPENDSON", 2);
        assertThat(two).extracting(r -> r.entity().path(), Related::distance, Related::via)
                .containsExactly(tuple(B, 1, null), tuple(C, 2, B));

        // the cycle closes at depth 3: A itself is never listed, and the walk ends
        List<Related> three = relations.walk(A, Direction.OUTGOING, "dependsOn", 3);
        assertThat(three).extracting(r -> r.entity().path()).containsExactly(B, C);
        assertThat(relations.walk(A, Direction.OUTGOING, "dependsOn", 99))
                .extracting(r -> r.entity().path()).containsExactly(B, C);

        List<Related> incoming = relations.walk(A, Direction.INCOMING, "dependsOn", 2);
        assertThat(incoming).extracting(r -> r.entity().path(), Related::distance, Related::via)
                .containsExactly(tuple(C, 1, null), tuple(B, 2, C));
    }

    @Test
    void scopeIsTheDocumentAndItsNeighboursInBothDirections() throws IOException {
        Path chain = Files.createDirectories(root.resolve("chain"));
        String[] targets = {"two", "three", "four", "nowhere"};
        String[] ids = {"one", "two", "three", "four"};
        for (int i = 0; i < ids.length; i++) {
            Files.writeString(chain.resolve(ids[i] + ".md"),
                    "---\ntype: Thing\nid: %s\nrelations:\n  next: [%s]\n---\n# %s\n".formatted(ids[i], targets[i], ids[i]));
        }
        ConceptRelations chained = new ConceptRelations(
                new DocumentRepository(RepositoryProperties.of("chain=" + chain), new MarkdownParser()));

        assertThat(chained.scope("chain/two.md", 1))
                .containsExactlyInAnyOrder("chain/two.md", "chain/one.md", "chain/three.md");
        assertThat(chained.scope("chain/two.md", 2))
                .containsExactlyInAnyOrder("chain/two.md", "chain/one.md", "chain/three.md", "chain/four.md");
        // an unresolved target adds nothing
        assertThat(chained.scope("chain/four.md", 1)).containsExactlyInAnyOrder("chain/four.md", "chain/three.md");
    }

    @Test
    void walkListsEveryRelationNameAndUnresolvedTargetsAtDistanceOne() {
        List<Related> all = relations.walk(A, Direction.OUTGOING, null, 2);
        assertThat(all).extracting(Related::relation, r -> r.entity() == null ? r.unresolvedText() : r.entity().path(),
                        Related::distance)
                .containsExactly(
                        tuple("dependsOn", B, 1),
                        tuple("zzRelates", B, 1),
                        tuple("broken", "nope-target", 1),
                        tuple("broken", B, 1),
                        tuple("dependsOn", C, 2));
    }

    @Test
    void incomingRelationsOfADocumentReachedByIdFromAnotherFolder() {
        assertThat(relations.incoming(A)).extracting(Relation::name, Relation::source)
                .containsExactly(tuple("about", "alpha/notes/by-bare-word.md"), tuple("dependsOn", C));
    }

    @Test
    void invalidateRebuildsTheGraph() throws IOException {
        assertThat(relations.outgoing("alpha/plain.md")).isEmpty();
        Files.writeString(root.resolve("alpha/plain.md"), "---\nrelations: { uses: [a-id] }\n---\n# Plain\n");
        assertThat(relations.outgoing("alpha/plain.md")).isEmpty();
        relations.invalidate();
        assertThat(relations.outgoing("alpha/plain.md")).extracting(Relation::target).containsExactly(A);
    }

    // ----- configured front matter keys (knowledge.relations.keys) -----

    private ConceptRelations withKeys(Path dir, String... keys) {
        DocumentRepository repository = new DocumentRepository(RepositoryProperties.of("keys=" + dir), new MarkdownParser());
        return new ConceptRelations(repository, new RelationProperties(List.of(keys)));
    }

    @Test
    void configuredKeysMergeWithDeclaredRelations() throws IOException {
        Path dir = Files.createDirectories(root.resolve("keys"));
        Files.writeString(dir.resolve("cap.md"), "---\ntype: Group\nid: cap\n---\n# Cap\n");
        Files.writeString(dir.resolve("other.md"), "---\ntype: Thing\n---\n# Other\n");
        Files.writeString(dir.resolve("doc.md"), """
                ---
                type: Thing
                capability: "/cap.md"
                relations:
                  capability: [cap.md]
                  uses: [other.md]
                ---
                # Doc
                """);

        ConceptRelations configured = withKeys(dir, "capability");
        // the same fact from both places is one relation; declared relations come first
        assertThat(configured.outgoing("keys/doc.md")).extracting(Relation::name, Relation::target)
                .containsExactly(tuple("capability", "keys/cap.md"), tuple("uses", "keys/other.md"));
        assertThat(configured.incoming("keys/cap.md")).extracting(Relation::name, Relation::source)
                .containsExactly(tuple("capability", "keys/doc.md"));

        // a key that is not configured, or written in another case, is not a relation
        assertThat(withKeys(dir, "Capability", "owner").outgoing("keys/doc.md")).extracting(Relation::name, Relation::target)
                .containsExactly(tuple("capability", "keys/cap.md"), tuple("uses", "keys/other.md"));
        Files.writeString(dir.resolve("plain-key.md"), "---\ntype: Thing\ncapability: cap\n---\n# Plain key\n");
        assertThat(withKeys(dir).outgoing("keys/plain-key.md")).isEmpty();
        assertThat(withKeys(dir, "capability").outgoing("keys/plain-key.md")).extracting(Relation::name, Relation::target)
                .containsExactly(tuple("capability", "keys/cap.md"));
    }

    @Test
    void configuredKeyWithUnusableValueIsSkippedAndUnresolvedIsKept() throws IOException {
        Path dir = Files.createDirectories(root.resolve("keys"));
        Files.writeString(dir.resolve("cap.md"), "---\ntype: Group\n---\n# Cap\n");
        Files.writeString(dir.resolve("doc.md"), """
                ---
                type: Thing
                capability: "nowhere"
                actors: { not: a-reference }
                owner: [cap.md, { nested: thing }, 42, ""]
                self: doc.md
                relations:
                  uses: [cap.md]
                ---
                # Doc
                """);

        ConceptRelations configured = withKeys(dir, "capability", "actors", "owner", "self", "absent");
        assertThat(configured.outgoing("keys/doc.md")).extracting(Relation::name, Relation::target, Relation::targetText)
                .containsExactly(
                        tuple("uses", "keys/cap.md", "cap.md"),
                        tuple("capability", null, "nowhere"),
                        tuple("owner", "keys/cap.md", "cap.md"),
                        tuple("owner", null, "42"));
    }
}
