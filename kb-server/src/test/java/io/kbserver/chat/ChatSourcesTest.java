package io.kbserver.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The documents a chat answer lists as its sources: only what the tools found or read, only real documents. */
class ChatSourcesTest {

    private static final Set<String> KNOWN = Set.of("sample/guides/loans.md", "sample/concepts/renewal.md",
            "sample/index.md", "other/fees.md");

    private static final String SEARCH_RESULT = """
            ## Knowledge base search: "renewal"
            Mode: BM25 keyword only — 3 of 3 matching sections

            ### 1. [sample] `sample/concepts/renewal.md#how-it-works`
            **Renewal > How it works** (lines 3-9)

            > See [loans](../guides/loans.md) and `sample/made-up.md`.

            ### 2. [sample] `sample/guides/loans.md#renewals`
            ### 3. [sample] `sample/concepts/renewal.md#limits`
            """;

    @Test
    void searchCitationsInFirstSeenOrderWithoutAnchorsOrDuplicates() {
        ChatSources sources = new ChatSources(KNOWN);
        sources.record("searchKnowledgeBase", Map.of("query", "renewal"), SEARCH_RESULT);
        assertEquals(List.of("sample/concepts/renewal.md", "sample/guides/loans.md"), sources.list());
    }

    @Test
    void aReadAddsTheDocumentItRead() {
        ChatSources sources = new ChatSources(KNOWN);
        sources.record("readKnowledgeBase", Map.of("path", "sample/guides/loans.md"),
                "## `sample/guides/loans.md`\n\n**Type:** Guide\n\nLinks to `other/fees.md`.");
        sources.record("searchKnowledgeBase", Map.of("query", "x"), SEARCH_RESULT);
        assertEquals(List.of("sample/guides/loans.md", "sample/concepts/renewal.md"), sources.list(),
                "links inside a read document are not sources; the search adds its own hits after the read");
    }

    @Test
    void aReadUnderAFormerPathListsTheCurrentPath() {
        ChatSources sources = new ChatSources(KNOWN);
        sources.record("readKnowledgeBase", Map.of("path", "sample/old/loans.md"),
                "Moved: `sample/old/loans.md` is now `sample/guides/loans.md`.\n\n## `sample/guides/loans.md`\n");
        assertEquals(List.of("sample/guides/loans.md"), sources.list());
    }

    @Test
    void aFailedReadAddsNothing() {
        ChatSources sources = new ChatSources(KNOWN);
        sources.record("readKnowledgeBase", Map.of("path", "sample/guides/loans.md"),
                "Error: Document not found: sample/guides/loans.md");
        sources.record("readKnowledgeBase", Map.of("path", "../secret.md"), "Error: path escapes the repository");
        assertEquals(List.of(), sources.list());
    }

    @Test
    void keepsOnlyKnownDocuments() {
        ChatSources sources = new ChatSources(KNOWN);
        sources.record("getRelatedKnowledge", Map.of("entity", "x"),
                "- partOf → `sample/index.md`\n- owner → `../../etc/passwd.md`\n- `C:/secret.md` `/abs/x.md` `sample\\guides\\loans.md`");
        assertEquals(List.of("sample/index.md", "sample/guides/loans.md"), sources.list());
    }

    @Test
    void otherToolsAndNullResultsAreIgnored() {
        ChatSources sources = new ChatSources(KNOWN);
        sources.record("getKnowledgeBaseOverview", Map.of(), "- `sample/guides/loans.md`");
        sources.record("searchKnowledgeBase", Map.of(), null);
        sources.record("unknownTool", Map.of(), "`sample/index.md`");
        assertEquals(List.of(), sources.list(), "the overview lists everything; it does not make a document a source");
    }
}
