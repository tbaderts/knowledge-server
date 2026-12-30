package io.kbserver.api;

import java.util.List;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.ConceptLinks.Link;
import io.kbserver.docs.DocumentNotFoundException;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.DocumentRepository.DocContent;
import io.kbserver.docs.DocumentRepository.DocMeta;
import io.kbserver.docs.KnowledgeRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.MarkdownParser.DocSection;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.index.KnowledgeIndexService.SearchHit;
import io.kbserver.index.KnowledgeIndexService.SearchMode;
import io.kbserver.index.KnowledgeIndexService.SearchResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * REST API of the knowledge base, consumed by the kb-explorer web application. Backed by the
 * embedded Lucene knowledge index over the configured knowledge repositories.
 *
 * Scores are fused rank scores (BM25 + RRF), not term counts. Every listing and search takes an
 * optional {@code repository} filter; an unknown repository name and a {@code topK} below 1 are a
 * 400, a document that does not exist is a 404, all as Problem+JSON.
 *
 * Active with the 'local' profile (run-server / bootRun) and the 'dev' profile (docker compose),
 * the two profiles that run the reactive web server; not in pure stdio mode.
 */
@Slf4j
@Profile({"local", "dev"})
@RestController
@RequestMapping("/api/kb")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:5174", "http://localhost:5175", "http://localhost:5176", "http://localhost:5177"})
public class KnowledgeApiController {

    private final DocumentRepository documentRepository;
    private final MarkdownParser markdownParser;
    private final KnowledgeIndexService index;
    private final ConceptLinks conceptLinks;
    private final ConceptRelations conceptRelations;

    public KnowledgeApiController(DocumentRepository documentRepository,
                                  MarkdownParser markdownParser,
                                  KnowledgeIndexService index,
                                  ConceptLinks conceptLinks,
                                  ConceptRelations conceptRelations) {
        this.documentRepository = documentRepository;
        this.markdownParser = markdownParser;
        this.index = index;
        this.conceptLinks = conceptLinks;
        this.conceptRelations = conceptRelations;
    }

    /** The configured knowledge repositories, available or not; host paths are not exposed. */
    @GetMapping("/repositories")
    public ResponseEntity<List<RepositoryInfo>> repositories() {
        log.info("[API] GET /api/kb/repositories");
        List<DocMeta> docs = documentRepository.listAll();
        return ResponseEntity.ok(documentRepository.getRepositories().stream()
                .map(r -> new RepositoryInfo(r.name(), r.available(),
                        (int) docs.stream().filter(d -> r.name().equals(d.repository()) && d.concept()).count()))
                .toList());
    }

    /** Outgoing links (with existence) and backlinks of a document; empty lists for unknown paths. */
    @GetMapping("/documents/links")
    public ResponseEntity<LinksResponse> links(@RequestParam String path) {
        log.info("[API] GET /api/kb/documents/links?path={}", path);
        return ResponseEntity.ok(new LinksResponse(conceptLinks.outgoing(path), conceptLinks.backlinks(path)));
    }

    /**
     * The names of a document, the typed relations it declares (an unresolved target has no
     * {@code target}, only its text) and the relations other documents declare to it; empty lists
     * for unknown paths.
     */
    @GetMapping("/documents/relations")
    public ResponseEntity<RelationsResponse> relations(@RequestParam String path) {
        log.info("[API] GET /api/kb/documents/relations?path={}", path);
        List<String> names = conceptRelations.entity(path).map(ConceptRelations.Entity::names).orElse(List.of());
        List<OutgoingRelation> outgoing = conceptRelations.outgoing(path).stream()
                .map(r -> new OutgoingRelation(r.name(), r.target(), titleOf(r.target()), r.targetText()))
                .toList();
        List<IncomingRelation> incoming = conceptRelations.incoming(path).stream()
                .map(r -> new IncomingRelation(r.name(), r.source(), titleOf(r.source())))
                .toList();
        return ResponseEntity.ok(new RelationsResponse(names, outgoing, incoming));
    }

    private String titleOf(String path) {
        return path == null ? null : conceptRelations.entity(path).map(ConceptRelations.Entity::title).orElse(null);
    }

    @GetMapping("/documents")
    public ResponseEntity<List<DocMeta>> listDocuments(@RequestParam(required = false) String repository) {
        log.info("[API] GET /api/kb/documents?repository={}", repository);
        return ResponseEntity.ok(documentRepository.listAll(checkedRepository(repository)));
    }

    @GetMapping("/documents/read")
    public ResponseEntity<DocContent> readDocument(
            @RequestParam String path,
            @RequestParam(required = false) Integer offset,
            @RequestParam(required = false) Integer limit) {
        log.info("[API] GET /api/kb/documents/read?path={}", path);
        String content = documentRepository.readContent(path);
        int length = content.length();
        int from = offset == null ? 0 : Math.clamp(offset, 0, length);
        int to = limit == null ? length : Math.clamp((long) from + Math.max(0, limit), from, length);
        return ResponseEntity.ok(new DocContent(path, content.substring(from, to), length, from, to));
    }

    @GetMapping("/documents/sections")
    public ResponseEntity<List<DocSection>> listSections(@RequestParam String path) {
        log.info("[API] GET /api/kb/documents/sections?path={}", path);
        // Sections of the body: a YAML comment in the front matter is not a heading; line numbers are the file's
        return ResponseEntity.ok(markdownParser.extractSections(documentRepository.readBody(path)));
    }

    @GetMapping("/search/keyword")
    public ResponseEntity<List<KeywordHit>> keywordSearch(
            @RequestParam String query,
            @RequestParam(required = false, defaultValue = "10") Integer topK,
            @RequestParam(required = false) String filterStatus,
            @RequestParam(required = false) String filterCategory,
            @RequestParam(required = false) String filterType,
            @RequestParam(required = false) String filterTag,
            @RequestParam(required = false) String repository) {
        log.info("[API] GET /api/kb/search/keyword?query={}&repository={}", query, repository);
        int k = checkedTopK(topK);
        SearchResponse response = index.search(query, k, filterCategory, filterStatus,
                filterType, filterTag, checkedRepository(repository), SearchMode.KEYWORD);
        List<KeywordHit> hits = response.hits().stream()
                .map(h -> new KeywordHit(h.path(), h.score(), snippet(h), h.repository()))
                .toList();
        return ResponseEntity.ok(hits);
    }

    @GetMapping("/search/semantic")
    public Mono<ResponseEntity<List<HybridHit>>> semanticSearch(
            @RequestParam String query,
            @RequestParam(required = false, defaultValue = "10") Integer topK,
            @RequestParam(required = false) String filterType,
            @RequestParam(required = false) String filterTag,
            @RequestParam(required = false) String repository) {
        log.info("[API] GET /api/kb/search/semantic?query={}&repository={}", query, repository);
        String repo = checkedRepository(repository);
        int k = checkedTopK(topK);
        return Mono.fromCallable(() -> ResponseEntity.ok(toHybridHits(
                        index.search(query, k, null, null, filterType, filterTag, repo, SearchMode.SEMANTIC))))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/search/hybrid")
    public Mono<ResponseEntity<List<HybridHit>>> hybridSearch(
            @RequestParam String query,
            @RequestParam(required = false, defaultValue = "10") Integer topK,
            @RequestParam(required = false) Double keywordWeight,
            @RequestParam(required = false) Double semanticWeight,
            @RequestParam(required = false) String filterType,
            @RequestParam(required = false) String filterTag,
            @RequestParam(required = false) String repository) {
        // Weights are accepted for API compatibility but ignored:
        // Reciprocal Rank Fusion is weight-free by design.
        log.info("[API] GET /api/kb/search/hybrid?query={}&repository={}", query, repository);
        String repo = checkedRepository(repository);
        int k = checkedTopK(topK);
        return Mono.fromCallable(() -> ResponseEntity.ok(toHybridHits(
                        index.search(query, k, null, null, filterType, filterTag, repo, SearchMode.HYBRID))))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/health")
    public ResponseEntity<HealthResponse> health() {
        var stats = index.getStats();
        return ResponseEntity.ok(new HealthResponse("Knowledge API is running", stats.documentCount()));
    }

    /** An unknown repository filter: 400. */
    @ExceptionHandler(UnknownRepositoryException.class)
    public ResponseEntity<ProblemDetail> unknownRepository(UnknownRepositoryException e) {
        return problem(HttpStatus.BAD_REQUEST, "Unknown repository", e);
    }

    /** A {@code topK} that asks for no results: 400. */
    @ExceptionHandler(InvalidTopKException.class)
    public ResponseEntity<ProblemDetail> invalidTopK(InvalidTopKException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid topK", e);
    }

    /** No such document, or a path outside the repositories: 404, without telling which of the two. */
    @ExceptionHandler(DocumentNotFoundException.class)
    public ResponseEntity<ProblemDetail> documentNotFound(DocumentNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Document not found", e);
    }

    // ----- helpers -----

    /** An RFC 7807 Problem+JSON answer. */
    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String title, RuntimeException e) {
        log.info("[API] {}", e.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setTitle(title);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    /** The repository filter, null when absent; an unknown name is rejected. */
    private String checkedRepository(String repository) {
        if (!StringUtils.hasText(repository)) {
            return null;
        }
        String name = repository.trim();
        if (!documentRepository.hasRepository(name)) {
            throw new UnknownRepositoryException("Unknown repository '" + name + "'. Known: "
                    + String.join(", ", documentRepository.getRepositories().stream()
                            .map(KnowledgeRepository::name).toList()));
        }
        return name;
    }

    private static int checkedTopK(int topK) {
        if (topK < 1) {
            throw new InvalidTopKException("topK must be at least 1, was " + topK);
        }
        return topK;
    }

    private static List<HybridHit> toHybridHits(SearchResponse response) {
        return response.hits().stream().map(h -> new HybridHit(
                h.path(),
                rrfContribution(h.keywordRank()),
                rrfContribution(h.vectorRank()),
                h.score(),
                snippet(h),
                matchType(h),
                h.repository()))
                .toList();
    }

    private static double rrfContribution(Integer rank) {
        return rank == null ? 0.0 : 1.0 / (60 + rank);
    }

    private static String matchType(SearchHit hit) {
        if (hit.keywordRank() != null && hit.vectorRank() != null) return "hybrid";
        return hit.keywordRank() != null ? "keyword" : "semantic";
    }

    private static String snippet(SearchHit hit) {
        String text = hit.text().strip().replace('\n', ' ');
        String prefix = "[" + hit.breadcrumb() + "] ";
        int max = 240;
        if (prefix.length() + text.length() <= max) return prefix + text;
        return prefix + text.substring(0, Math.max(0, max - prefix.length())) + " …";
    }

    /** A repository filter that names no configured repository. */
    static class UnknownRepositoryException extends RuntimeException {
        UnknownRepositoryException(String message) { super(message); }
    }

    /** A {@code topK} below 1. */
    static class InvalidTopKException extends RuntimeException {
        InvalidTopKException(String message) { super(message); }
    }

    // ----- response records (the shapes kb-explorer's api.ts consumes) -----

    public record RepositoryInfo(String name, boolean available, int documentCount) {}
    public record KeywordHit(String path, double score, String snippet, String repository) {}
    public record HybridHit(String path, double keywordScore, double semanticScore,
                            double hybridScore, String snippet, String matchType, String repository) {}
    public record HealthResponse(String status, int documentCount) {}
    public record LinksResponse(List<Link> outgoing, List<String> backlinks) {}
    public record RelationsResponse(List<String> names, List<OutgoingRelation> outgoing,
                                    List<IncomingRelation> incoming) {}
    /** {@code target} and {@code title} are null when {@code targetText} matched no document. */
    public record OutgoingRelation(String relation, String target, String title, String targetText) {}
    public record IncomingRelation(String relation, String source, String title) {}
}
