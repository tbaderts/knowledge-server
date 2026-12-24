package io.kbserver.kb;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptLinks.Link;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.ConceptRelations.Direction;
import io.kbserver.docs.ConceptRelations.Entity;
import io.kbserver.docs.ConceptRelations.Lookup;
import io.kbserver.docs.ConceptRelations.Related;
import io.kbserver.docs.ConceptRelations.Relation;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.DocumentRepository.DocMeta;
import io.kbserver.docs.MarkdownAnchors;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.MarkdownParser.DocSection;
import io.kbserver.docs.FrontMatter;
import io.kbserver.docs.KnowledgeRepository;
import io.kbserver.docs.OkfMetadata;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.index.KnowledgeIndexService.IndexStats;
import io.kbserver.index.KnowledgeIndexService.SearchHit;
import io.kbserver.index.KnowledgeIndexService.SearchResponse;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * The consolidated agent-facing knowledge base tools.
 *
 * Three tools replace the previous eight overlapping search/read variants:
 * <ol>
 *   <li>{@code getKnowledgeBaseOverview} — orientation: what exists, where</li>
 *   <li>{@code searchKnowledgeBase} — one search entry point (hybrid BM25 +
 *       vector + RRF, falling back to BM25-only automatically)</li>
 *   <li>{@code readKnowledgeBase} — read a doc or a cited section in full</li>
 * </ol>
 *
 * All results carry stable {@code path#anchor} citations that feed directly
 * into {@code readKnowledgeBase}. Responses are markdown for reliable model
 * consumption.
 */
@Slf4j
@Component
public class KnowledgeBaseTools {

    private static final int DEFAULT_TOP_K = 5;
    private static final int MAX_TOP_K = 20;
    private static final int EXCERPT_CHARS = 400;

    private final KnowledgeIndexService index;
    private final DocumentRepository documentRepository;
    private final MarkdownParser markdownParser;
    private final ConceptLinks conceptLinks;
    private final ConceptRelations conceptRelations;

    public KnowledgeBaseTools(KnowledgeIndexService index,
                              DocumentRepository documentRepository,
                              MarkdownParser markdownParser,
                              ConceptLinks conceptLinks,
                              ConceptRelations conceptRelations) {
        this.index = index;
        this.documentRepository = documentRepository;
        this.markdownParser = markdownParser;
        this.conceptLinks = conceptLinks;
        this.conceptRelations = conceptRelations;
    }

    // ------------------------------------------------------------------
    // searchKnowledgeBase
    // ------------------------------------------------------------------

    @Tool(name = "searchKnowledgeBase", resultConverter = PlainTextResultConverter.class, description = """
            Search the knowledge repositories (specifications, concepts, decisions, guides). \
            Hybrid retrieval: BM25 keyword search + semantic vector search, fused by rank. \
            Returns the most relevant sections with stable citations of the form 'repository/path#anchor', \
            each labelled with its knowledge repository. \
            To read a result in full, pass its path and anchor to readKnowledgeBase. \
            Call getKnowledgeBaseOverview first in a session to see which repositories and documents exist. \
            Each hit states the document's type, status and trust tier (unverified, machine-confirmed, \
            human-reviewed). Optional filters, all must match: \
            repository (one knowledge repository by name, as listed in the overview), \
            type (OKF concept type, e.g. 'Capability', 'Requirement', 'Specification', 'Interface', 'Decision'), \
            tag (one tag), \
            status ('draft', 'stable', 'deprecated'; legacy 'Active'/'Complete' mean stable, 'Draft' means draft; \
            deprecated documents are left out unless status='deprecated' is asked for), \
            category (top-level folder of a repository, e.g. 'architecture' or 'concepts') \
            and relatedTo (a document path, id or name: search only that document and the documents related \
            to it through typed relations, in both directions; relatedDepth, 1 to 3, widens that to documents \
            further away). An unknown relatedTo gives no results and says so.""")
    public String searchKnowledgeBase(String query,
                                      @ToolParam(required = false, description = "Number of results, 1 to 20 (default 5)")
                                      Integer topK,
                                      @ToolParam(required = false, description = "Limit results to one category (top-level folder of a repository)")
                                      String category,
                                      @ToolParam(required = false, description = "Limit results to one status: 'draft', 'stable' or 'deprecated' (default: all but deprecated)")
                                      String status,
                                      @ToolParam(required = false, description = "Limit results to documents of one type (front matter 'type')")
                                      String type,
                                      @ToolParam(required = false, description = "Limit results to documents with this tag")
                                      String tag,
                                      @ToolParam(required = false, description = "Limit results to one knowledge repository (see getKnowledgeBaseOverview)")
                                      String repository,
                                      @ToolParam(required = false, description = "Search only one document and the documents related to it: a document path, front matter id or name (see getRelatedKnowledge)")
                                      String relatedTo,
                                      @ToolParam(required = false, description = "With relatedTo: how many relation steps count as related, 1 (default) to 3")
                                      Integer relatedDepth) {
        log.info("[MCP] searchKnowledgeBase query='{}' topK={} category={} status={} type={} tag={} repository={} "
                        + "relatedTo={} relatedDepth={}",
                query, topK, category, status, type, tag, repository, relatedTo, relatedDepth);
        if (!StringUtils.hasText(query)) {
            return "Error: query must not be empty.";
        }
        StringBuilder md = new StringBuilder();
        md.append("## Knowledge base search: \"").append(query).append("\"\n");
        String repo = StringUtils.hasText(repository) ? repository.trim() : null;
        if (repo != null && !documentRepository.hasRepository(repo)) {
            md.append("Results: 0\n\n");
            md.append("Unknown repository '").append(repo).append("'. Known: ")
              .append(String.join(", ", documentRepository.getRepositories().stream()
                      .map(KnowledgeRepository::name).toList()))
              .append("\n");
            return md.toString();
        }
        // relatedTo: the search covers one document and the documents related to it
        Entity scopeOf = null;
        Set<String> scope = null;
        int scopeDepth = 1;
        if (StringUtils.hasText(relatedTo)) {
            String asked = relatedTo.strip();
            Lookup lookup = conceptRelations.lookup(asked);
            if (lookup.entity() == null) {
                md.append("Results: 0\n\n");
                if (lookup.candidates().isEmpty()) {
                    md.append("relatedTo: no document with path, id or name '").append(asked).append("'.\n")
                      .append("Use getKnowledgeBaseOverview() to list the documents.\n");
                } else {
                    md.append("relatedTo '").append(asked)
                      .append("' matches several documents. Search again with one of these paths:\n");
                    lookup.candidates().forEach(c -> md.append("- `").append(c.path()).append("`\n"));
                }
                return md.toString();
            }
            scopeOf = lookup.entity();
            scopeDepth = relatedDepth == null || relatedDepth < 1 ? 1
                    : Math.min(relatedDepth, ConceptRelations.MAX_DEPTH);
            scope = new LinkedHashSet<>();
            scope.add(scopeOf.path());
            for (Direction direction : Direction.values()) {
                for (Related related : conceptRelations.walk(scopeOf.path(), direction, null, scopeDepth)) {
                    if (related.entity() != null) {
                        scope.add(related.entity().path());
                    }
                }
            }
        }

        int k = topK == null || topK <= 0 ? DEFAULT_TOP_K : Math.min(topK, MAX_TOP_K);
        SearchResponse response = index.search(query, k, category, status, type, tag, repo, scope,
                KnowledgeIndexService.SearchMode.HYBRID);

        md.append("Mode: ").append(response.usedVectorSearch()
                ? "hybrid (BM25 + semantic, rank-fused)" : "BM25 keyword only").append(" — ");
        md.append(response.hits().size()).append(" of ")
                .append(response.totalMatches()).append(" matching sections");
        if (repo != null) md.append(" in repository ").append(repo);
        md.append("\n");
        if (scope != null) {
            md.append("Scope: `").append(scopeOf.path()).append("`");
            if (scope.size() == 1) {
                md.append(" only: it has no related documents");
                long unresolved = conceptRelations.outgoing(scopeOf.path()).stream().filter(r -> !r.resolved()).count();
                if (unresolved > 0) {
                    md.append(" (").append(unresolved).append(unresolved == 1 ? " relation target is" : " relation targets are")
                      .append(" unresolved, see getRelatedKnowledge)");
                }
            } else {
                md.append(" and its related documents (depth ").append(scopeDepth).append("): ")
                  .append(scope.size()).append(" documents in scope");
            }
            if (relatedDepth != null && relatedDepth > ConceptRelations.MAX_DEPTH) {
                md.append(" · relatedDepth limited to ").append(ConceptRelations.MAX_DEPTH).append(" (the maximum)");
            }
            md.append("\n");
        }
        md.append("\n");

        if (response.hits().isEmpty()) {
            md.append("No matches. Suggestions:\n");
            md.append("- Try different terms, or drop a filter\n");
            md.append("- Call getKnowledgeBaseOverview() to browse all repositories, documents and sections\n");
            if (scope != null) {
                md.append("- Drop relatedTo to search all documents\n");
            }
            return md.toString();
        }

        int i = 1;
        for (SearchHit hit : response.hits()) {
            md.append("### ").append(i++).append(". [").append(hit.repository()).append("] `")
              .append(hit.citation()).append("`\n");
            md.append("**").append(hit.breadcrumb()).append("**");
            md.append(" (lines ").append(hit.startLine()).append("-").append(hit.endLine()).append(")");
            String facets = facets(hit.type(), hit.status(), hit.trustTier());
            if (!facets.isEmpty()) md.append(" — ").append(facets);
            md.append(" — ").append(scoreAndRanks(hit));
            md.append("\n\n");
            md.append(quote(excerpt(hit.text()))).append("\n\n");
        }

        if (response.totalMatches() > response.hits().size()) {
            md.append("_").append(response.totalMatches() - response.hits().size())
              .append(" further matching sections — refine the query or raise topK (max ")
              .append(MAX_TOP_K).append(")._\n");
        }
        md.append("\nTo read any result in full: `readKnowledgeBase(path, anchor)`.\n");
        return md.toString();
    }

    /** Search without a relatedTo scope. */
    public String searchKnowledgeBase(String query, Integer topK, String category, String status,
                                      String type, String tag, String repository) {
        return searchKnowledgeBase(query, topK, category, status, type, tag, repository, null, null);
    }

    /** Search across all repositories (no repository filter). */
    public String searchKnowledgeBase(String query, Integer topK, String category, String status,
                                      String type, String tag) {
        return searchKnowledgeBase(query, topK, category, status, type, tag, null);
    }

    // ------------------------------------------------------------------
    // readKnowledgeBase
    // ------------------------------------------------------------------

    @Tool(name = "readKnowledgeBase", resultConverter = PlainTextResultConverter.class, description = """
            Read a knowledge base document or a single section of it. \
            'path' is a document path as returned by searchKnowledgeBase or getKnowledgeBaseOverview \
            (e.g. 'handbook/concepts/onboarding.md': the repository name, then the path). A former path of a document that \
            has moved still works: the answer starts with a 'Moved:' line naming the current path. \
            'anchor' (optional) selects one section by its anchor from a citation 'path#anchor' \
            (a section title also works). Without an anchor the whole document is returned: \
            first its metadata (type, status, trust tier, tags, description), then the body with its \
            section outline, then its outgoing links and the documents that cite it, and, when the \
            document declares or receives typed relations, those relations (see getRelatedKnowledge). \
            Use offset/limit (characters of the body) to paginate very long documents.""")
    public String readKnowledgeBase(String path,
                                    @ToolParam(required = false, description = "Read only this section: the anchor from a citation, or the section title (default: the whole document)")
                                    String anchor,
                                    @ToolParam(required = false, description = "First character of the body to return, for long documents (default 0)")
                                    Integer offset,
                                    @ToolParam(required = false, description = "Maximum number of characters of the body to return (default: up to the end)")
                                    Integer limit) {
        log.info("[MCP] readKnowledgeBase path={} anchor={} offset={} limit={}", path, anchor, offset, limit);
        if (!StringUtils.hasText(path)) {
            return "Error: path must be provided.";
        }
        DocumentRepository.ResolvedDoc doc;
        try {
            doc = documentRepository.readResolved(path.trim());
        } catch (Exception e) {
            return "Error: " + e.getMessage() + "\nUse getKnowledgeBaseOverview() to list valid paths.";
        }
        String raw = doc.content();
        // A document found under a former id is shown under its current path
        String shownPath = doc.movedFrom() == null ? path.trim() : doc.path();
        String moved = doc.movedFrom() == null ? ""
                : "> Moved: `" + doc.movedFrom() + "` is now `" + doc.path() + "`.\n\n";
        FrontMatter frontMatter = FrontMatter.parse(raw);
        // The body keeps the file's line numbers: front matter lines are blank, not removed
        String body = frontMatter.blankedContent();

        if (StringUtils.hasText(anchor)) {
            return moved + readSection(shownPath, body, anchor.trim());
        }
        OkfMetadata okf = OkfMetadata.derive(frontMatter, markdownParser.extractMetadata(raw), Instant.now());
        return moved + readWholeDoc(shownPath, body, okf, offset, limit);
    }

    private String readSection(String path, String content, String anchor) {
        String[] lines = content.split("\n", -1);
        List<DocSection> sections = markdownParser.extractSections(content);
        List<String> anchors = MarkdownAnchors.assignAnchors(sections);

        int found = -1;
        for (int i = 0; i < sections.size(); i++) {
            if (anchors.get(i).equalsIgnoreCase(anchor)
                    || sections.get(i).title().equalsIgnoreCase(anchor)
                    || MarkdownAnchors.slugify(sections.get(i).title()).equalsIgnoreCase(
                            MarkdownAnchors.slugify(anchor))) {
                found = i;
                break;
            }
        }
        if (found < 0) {
            StringBuilder md = new StringBuilder();
            md.append("Error: no section with anchor '").append(anchor).append("' in ").append(path).append(".\n\n");
            md.append("Available sections:\n");
            for (int i = 0; i < sections.size(); i++) {
                md.append("- `#").append(anchors.get(i)).append("` — ").append(sections.get(i).title()).append("\n");
            }
            return md.toString();
        }

        DocSection section = sections.get(found);
        String sectionText = markdownParser.extractSectionContent(lines, section);
        int endLine = section.lineNumber() + (int) sectionText.lines().count() - 1;

        StringBuilder md = new StringBuilder();
        md.append("## `").append(path).append("#").append(anchors.get(found)).append("`\n");
        md.append("Lines ").append(section.lineNumber()).append("-").append(endLine).append("\n\n");
        md.append(sectionText);
        return md.toString();
    }

    private String readWholeDoc(String path, String body, OkfMetadata okf, Integer offset, Integer limit) {
        // Offsets count characters of the body without the (blanked) front matter lines
        String content = body.stripLeading();
        int length = content.length();
        int from = offset == null ? 0 : Math.clamp(offset, 0, length);
        int to = limit == null ? length : Math.clamp((long) from + Math.max(0, limit), from, length);
        String slice = content.substring(from, to);

        StringBuilder md = new StringBuilder();
        md.append("## `").append(path).append("`");
        if (from > 0 || to < length) {
            md.append(" (characters ").append(from).append("-").append(to).append(" of ").append(length).append(")");
        }
        md.append("\n\n");
        if (from == 0) {
            md.append(metadataHeader(okf));
            documentRepository.repositoryOf(path)
                    .ifPresent(r -> md.append("**Repository:** ").append(r).append("\n\n"));
            conceptRelations.entity(path).filter(e -> !e.names().isEmpty())
                    .ifPresent(e -> md.append("**Names:** ").append(String.join(", ", e.names())).append("\n\n"));
        }
        md.append(slice);

        if (from == 0 && to == length) {
            md.append(linksSection(path));
            md.append(relationsSection(path));
            List<DocSection> sections = markdownParser.extractSections(body);
            List<String> anchors = MarkdownAnchors.assignAnchors(sections);
            if (!sections.isEmpty()) {
                md.append("\n\n---\n**Section outline** (use `readKnowledgeBase(path, anchor)` to re-read one):\n");
                for (int i = 0; i < sections.size(); i++) {
                    DocSection s = sections.get(i);
                    md.append("  ".repeat(Math.max(0, s.level() - 1)))
                      .append("- `#").append(anchors.get(i)).append("` ").append(s.title())
                      .append(" (line ").append(s.lineNumber()).append(")\n");
                }
            }
        } else if (to < length) {
            md.append("\n\n_Document continues — call again with offset=").append(to).append("._\n");
        }
        return md.toString();
    }

    // ------------------------------------------------------------------
    // getKnowledgeBaseOverview
    // ------------------------------------------------------------------

    @Tool(name = "getKnowledgeBaseOverview", resultConverter = PlainTextResultConverter.class, description = """
            Get an index of the knowledge repositories (unavailable ones are marked). By default it is compact: \
            for each repository its categories (top-level folders, with document counts) and one line per \
            concept with its title, path, type, status and trust tier. Navigation files (index.md, log.md) \
            are left out. Optional filters: repository (one repository by name), category (one top-level \
            folder, e.g. 'architecture') and type (one document type, e.g. 'Guide'). detailed=true adds each concept's tags, staleness, version, \
            a one-line description and its top-level sections with anchors; on a large knowledge base, \
            combine it with a repository or category filter. Call this once at the start of a session \
            for orientation, then use searchKnowledgeBase for questions and readKnowledgeBase to read \
            documents or sections.""")
    public String getKnowledgeBaseOverview(
            @ToolParam(required = false, description = "Limit the overview to one knowledge repository by name")
            String repository,
            @ToolParam(required = false, description = "Limit the overview to one category (top-level folder of a repository)")
            String category,
            @ToolParam(required = false, description = "true adds descriptions, tags and section anchors per concept (default false)")
            Boolean detailed,
            @ToolParam(required = false, description = "Limit the overview to documents of one type (front matter 'type', case-insensitive)")
            String type) {
        log.info("[MCP] getKnowledgeBaseOverview repository={} category={} detailed={} type={}",
                repository, category, detailed, type);
        String kind = StringUtils.hasText(type) ? type.trim() : null;
        String repo = StringUtils.hasText(repository) ? repository.trim() : null;
        String cat = StringUtils.hasText(category) ? category.trim() : null;
        boolean full = Boolean.TRUE.equals(detailed);
        List<KnowledgeRepository> repositories = documentRepository.getRepositories();

        StringBuilder md = new StringBuilder();
        md.append("# Knowledge Base Overview\n\n");
        if (repo != null && !documentRepository.hasRepository(repo)) {
            md.append("Unknown repository '").append(repo).append("'. Known: ")
              .append(String.join(", ", repositories.stream().map(KnowledgeRepository::name).toList()))
              .append("\n");
            return md.toString();
        }

        List<DocMeta> concepts = documentRepository.listAll().stream()
                .filter(DocMeta::concept)
                .filter(d -> repo == null || repo.equals(d.repository()))
                .toList();
        List<DocMeta> inCategory = cat == null ? concepts
                : concepts.stream().filter(d -> cat.equalsIgnoreCase(d.category())).toList();
        if (cat != null && inCategory.isEmpty()) {
            md.append("No documents in category '").append(cat).append("'. Categories: ")
              .append(String.join(", ", categoryCounts(concepts).keySet())).append("\n");
            return md.toString();
        }
        List<DocMeta> docs = kind == null ? inCategory
                : inCategory.stream().filter(d -> d.okf() != null && kind.equalsIgnoreCase(d.okf().type())).toList();
        if (kind != null && docs.isEmpty()) {
            md.append("No documents of type '").append(kind).append("'. Types: ")
              .append(String.join(", ", inCategory.stream()
                      .map(d -> d.okf() == null ? null : d.okf().type())
                      .filter(java.util.Objects::nonNull).distinct().sorted().toList()))
              .append("\n");
            return md.toString();
        }
        IndexStats stats = index.getStats();
        md.append("- Repositories: ").append(String.join(", ", documentRepository.getRepositories().stream()
                .map(r -> r.available() ? r.name() : r.name() + " (unavailable)").toList())).append("\n");
        md.append("- Documents: ").append(docs.size());
        if (repo != null || cat != null || kind != null) md.append(" matching the filter; whole index:");
        md.append(" (").append(stats.totalBytes() / 1024).append(" KB, ")
          .append(stats.chunkCount()).append(" indexed sections)\n");
        md.append("- Search: ").append(stats.vectorSearchEnabled()
                ? "hybrid — BM25 + semantic embeddings (" + stats.embeddingModel() + ")"
                : "BM25 keyword (semantic embeddings unavailable)").append("\n");
        if (stats.lastIndexedIso() != null) {
            md.append("- Indexed at: ").append(stats.lastIndexedIso()).append("\n");
        }
        if (repo != null || cat != null || kind != null) {
            md.append("- Filter: ");
            List<String> filters = new ArrayList<>();
            if (repo != null) filters.add("repository " + repo);
            if (cat != null) filters.add("category " + cat.toLowerCase(Locale.ROOT));
            if (kind != null) filters.add("type " + kind);
            md.append(String.join(", ", filters)).append("\n");
        }
        md.append("\n");

        for (KnowledgeRepository r : repositories) {
            if (repo != null && !repo.equals(r.name())) {
                continue;
            }
            if (!r.available()) {
                md.append("## Repository ").append(r.name()).append(" — unavailable (path not found)\n\n");
                continue;
            }
            List<DocMeta> repoDocs = docs.stream().filter(d -> r.name().equals(d.repository())).toList();
            if ((cat != null || kind != null) && repoDocs.isEmpty()) {
                continue;
            }
            md.append("## Repository ").append(r.name()).append(" (").append(repoDocs.size()).append(" documents)\n\n");
            if (cat == null) {
                Map<String, Integer> counts = categoryCounts(repoDocs);
                if (!counts.isEmpty()) {
                    md.append("Categories: ").append(String.join(", ", counts.entrySet().stream()
                            .map(e -> e.getKey() + " (" + e.getValue() + ")").toList())).append("\n\n");
                }
            }
            appendGroups(md, repoDocs, full);
        }
        if (!full) {
            md.append("_Compact view. For descriptions, tags and section anchors call again with detailed=true "
                    + "and a repository or category filter, or use searchKnowledgeBase._\n");
        }
        return md.toString();
    }

    /** The overview without a type filter. */
    public String getKnowledgeBaseOverview(String repository, String category, Boolean detailed) {
        return getKnowledgeBaseOverview(repository, category, detailed, null);
    }

    /** The compact overview of every repository. */
    public String getKnowledgeBaseOverview() {
        return getKnowledgeBaseOverview(null, null, null, null);
    }

    /** Categories (top-level folders) with their document counts, sorted by name; documents without one are left out. */
    private static Map<String, Integer> categoryCounts(List<DocMeta> docs) {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (DocMeta doc : docs) {
            if (doc.category() != null) {
                counts.merge(doc.category().toLowerCase(Locale.ROOT), 1, Integer::sum);
            }
        }
        return counts;
    }

    /** The documents of one repository, grouped by their folder: one line each, or in full. */
    private void appendGroups(StringBuilder md, List<DocMeta> docs, boolean full) {
        Map<String, List<DocMeta>> groups = new LinkedHashMap<>();
        for (DocMeta doc : docs) {
            String dir = groupOf(doc.path());
            groups.computeIfAbsent(dir, d -> new ArrayList<>()).add(doc);
        }

        for (Map.Entry<String, List<DocMeta>> group : groups.entrySet()) {
            md.append("### ").append(group.getKey()).append("\n\n");
            if (!full) {
                for (DocMeta doc : group.getValue()) {
                    md.append(compactLine(doc)).append("\n");
                }
                md.append("\n");
                continue;
            }
            for (DocMeta doc : group.getValue()) {
                OkfMetadata okf = doc.okf();
                md.append("#### ");
                if (okf != null && okf.title() != null) md.append(okf.title()).append(" — ");
                md.append("`").append(doc.path()).append("`\n");
                List<String> meta = new ArrayList<>();
                String facets = okf == null ? facets(null, doc.status(), null)
                        : facets(okf.type(), doc.status(), okf.trustTier());
                if (!facets.isEmpty()) meta.add(facets);
                if (okf != null && okf.stale()) meta.add("STALE");
                if (doc.version() != null) meta.add("v" + doc.version());
                if (doc.category() != null) meta.add(doc.category());
                meta.add((doc.size() / 1024) + " KB");
                md.append("_").append(String.join(" · ", meta)).append("_\n");
                String keys = projectKeys(okf);
                if (!keys.isEmpty()) md.append(keys).append("\n");

                try {
                    String content = documentRepository.readBody(doc.path());
                    String summary = okf != null && okf.description() != null
                            ? okf.description() : summarize(content);
                    if (!summary.isEmpty()) {
                        md.append(summary).append("\n");
                    }
                    List<DocSection> sections = markdownParser.extractSections(content);
                    List<String> anchors = MarkdownAnchors.assignAnchors(sections);
                    List<String> tocEntries = new ArrayList<>();
                    for (int i = 0; i < sections.size(); i++) {
                        if (sections.get(i).level() == 2) {
                            tocEntries.add("`#" + anchors.get(i) + "`");
                        }
                    }
                    if (!tocEntries.isEmpty()) {
                        md.append("Sections: ").append(String.join(", ", tocEntries)).append("\n");
                    }
                } catch (Exception e) {
                    log.debug("[MCP] Could not summarize {}: {}", doc.path(), e.getMessage());
                }
                md.append("\n");
            }
        }
    }

    // ----- helpers -----

    /** "- Title — `repo/path.md` · Type · status · trust · STALE": one concept on one line. */
    private static String compactLine(DocMeta doc) {
        OkfMetadata okf = doc.okf();
        StringBuilder line = new StringBuilder("- ");
        if (okf != null && okf.title() != null) line.append(okf.title()).append(" — ");
        line.append("`").append(doc.path()).append("`");
        String facets = okf == null ? facets(null, doc.status(), null)
                : facets(okf.type(), doc.status(), okf.trustTier());
        if (!facets.isEmpty()) line.append(" · ").append(facets);
        if (okf != null && okf.stale()) line.append(" · STALE");
        return line.toString();
    }

    /** "score 0.0325 · keyword #1 · semantic #3" — the fused score and the ranks it came from. */
    private static String scoreAndRanks(SearchHit hit) {
        StringBuilder s = new StringBuilder("score ").append(String.format(Locale.ROOT, "%.4f", hit.score()));
        if (hit.keywordRank() != null) s.append(" · keyword #").append(hit.keywordRank());
        if (hit.vectorRank() != null) s.append(" · semantic #").append(hit.vectorRank());
        return s.toString();
    }

    /** "Capability · draft · unverified": the facets that are known, joined. */
    private static String facets(String type, String status, String trustTier) {
        List<String> parts = new ArrayList<>();
        if (type != null) parts.add(type);
        if (status != null) parts.add(status);
        if (trustTier != null) parts.add(trustTier);
        return String.join(" · ", parts);
    }

    /** "Tags: a, b · Maturity: … · Id: … · Priority: … · Implementation: … · Capability: … · Updated: …" */
    private static String projectKeys(OkfMetadata okf) {
        if (okf == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (!okf.tags().isEmpty()) parts.add("Tags: " + String.join(", ", okf.tags()));
        if (okf.maturity() != null) parts.add("Maturity: " + okf.maturity());
        if (okf.id() != null) parts.add("Id: " + okf.id());
        if (okf.priority() != null) parts.add("Priority: " + okf.priority());
        if (okf.implementation() != null) parts.add("Implementation: " + okf.implementation());
        if (okf.capability() != null) parts.add("Capability: " + okf.capability());
        if (okf.updated() != null) parts.add("Updated: " + okf.updated());
        return String.join(" · ", parts);
    }

    /** The OKF metadata as a short markdown block, shown before the body of a whole-document read. */
    private static String metadataHeader(OkfMetadata okf) {
        if (okf == null || okf.type() == null) {
            return "";
        }
        List<String> fields = new ArrayList<>();
        fields.add("**Type:** " + okf.type());
        fields.add("**Status:** " + okf.status());
        fields.add("**Trust:** " + okf.trustTier());
        if (okf.stale()) fields.add("**Stale** since " + okf.staleAfter());
        if (okf.version() != null) fields.add("**Version:** " + okf.version());
        if (okf.updated() != null) fields.add("**Updated:** " + okf.updated());
        if (okf.maturity() != null) fields.add("**Maturity:** " + okf.maturity());
        if (okf.id() != null) fields.add("**Id:** " + okf.id());
        if (okf.priority() != null) fields.add("**Priority:** " + okf.priority());
        if (okf.implementation() != null) fields.add("**Implementation:** " + okf.implementation());
        if (okf.capability() != null) fields.add("**Capability:** " + okf.capability());
        if (!okf.tags().isEmpty()) fields.add("**Tags:** " + String.join(", ", okf.tags()));
        StringBuilder md = new StringBuilder(String.join(" · ", fields)).append("\n\n");
        if (okf.description() != null) {
            md.append("> ").append(okf.description()).append("\n\n");
        }
        return md.toString();
    }

    /** Outgoing links (broken ones marked) and backlinks of a document. */
    private String linksSection(String path) {
        List<Link> outgoing = conceptLinks.outgoing(path);
        List<String> backlinks = conceptLinks.backlinks(path);
        if (outgoing.isEmpty() && backlinks.isEmpty()) {
            return "";
        }
        StringBuilder md = new StringBuilder("\n\n---\n");
        if (!outgoing.isEmpty()) {
            md.append("### Links\n");
            for (Link link : outgoing) {
                md.append("- `").append(link.target()).append("`").append(link.exists() ? "" : " (broken)").append("\n");
            }
        }
        if (!backlinks.isEmpty()) {
            md.append("### Cited by\n");
            for (String source : backlinks) {
                md.append("- `").append(source).append("`\n");
            }
        }
        return md.toString();
    }

    /** Typed relations of a document: the ones it declares (unresolved ones marked), then the ones pointing at it. */
    private String relationsSection(String path) {
        List<Relation> outgoing = conceptRelations.outgoing(path);
        List<Relation> incoming = conceptRelations.incoming(path);
        if (outgoing.isEmpty() && incoming.isEmpty()) {
            return "";
        }
        StringBuilder md = new StringBuilder("\n\n---\n### Relations\n");
        for (Relation relation : outgoing) {
            md.append("- ").append(relation.name()).append(" → ");
            if (relation.resolved()) {
                md.append("`").append(relation.target()).append("`\n");
            } else {
                md.append(relation.targetText()).append(" (unresolved)\n");
            }
        }
        for (Relation relation : incoming) {
            md.append("- ").append(relation.name()).append(" ← `").append(relation.source()).append("`\n");
        }
        md.append("Use `getRelatedKnowledge(entity)` to filter them or to walk further.\n");
        return md.toString();
    }

    private static String groupOf(String path) {
        // "handbook/guides/setup/install.md" -> "setup" (the folder holding the document)
        String[] parts = path.split("/");
        return parts.length >= 3 ? parts[parts.length - 2] : "(root)";
    }

    /** First meaningful paragraph of the document, truncated. */
    static String summarize(String content) {
        for (String paragraph : content.split("\n\\s*\n")) {
            String p = paragraph.strip().replace("\n", " ");
            if (p.isEmpty() || p.startsWith("#") || p.startsWith("**") || p.startsWith("---")
                    || p.startsWith(">") || p.startsWith("|") || p.startsWith("```")
                    || p.startsWith("- ") || p.startsWith("* ")) {
                continue;
            }
            return p.length() <= 220 ? p : p.substring(0, 217) + "...";
        }
        return "";
    }

    private static String excerpt(String text) {
        // Drop the heading line (it is already in the breadcrumb) and compact whitespace
        String body = text.stripLeading();
        if (body.startsWith("#")) {
            int newline = body.indexOf('\n');
            body = newline > 0 ? body.substring(newline + 1) : "";
        }
        body = body.strip().replaceAll("\\n{3,}", "\n\n");
        if (body.length() > EXCERPT_CHARS) {
            int cut = body.lastIndexOf(' ', EXCERPT_CHARS);
            body = body.substring(0, cut > 0 ? cut : EXCERPT_CHARS) + " …";
        }
        return body;
    }

    private static String quote(String text) {
        return "> " + text.replace("\n", "\n> ");
    }
}
