package io.kbserver.docs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * Handles document discovery, path resolution, and file I/O across the configured knowledge
 * repositories. Shared between MCP tools, the REST API and the indexer.
 *
 * <p>Every document is named {@code <repository>/<path relative to the repository root>}: the
 * repository name (see {@link RepositoryProperties}) is the path prefix, so citations, links,
 * aliases and {@code kb://} resources from different repositories never collide.
 */
@Slf4j
@Component
public class DocumentRepository {

    private final List<KnowledgeRepository> repositories;
    private final MarkdownParser markdownParser;

    public DocumentRepository(RepositoryProperties properties, MarkdownParser markdownParser) {
        this.markdownParser = markdownParser;
        List<KnowledgeRepository> resolved = new ArrayList<>();
        for (RepositoryProperties.Repo repo : properties.repositories()) {
            Path root = Paths.get(repo.path()).toAbsolutePath().normalize();
            boolean available = Files.isDirectory(root);
            if (!available) {
                log.warn("[Docs] Knowledge repository '{}' unavailable: {} does not exist", repo.name(), root);
            }
            resolved.add(new KnowledgeRepository(repo.name(), root, available));
        }
        this.repositories = List.copyOf(resolved);
        if (repositories.isEmpty()) {
            log.warn("[Docs] No knowledge repositories configured (knowledge.repositories); serving no documents");
        }
        log.info("[Docs] Knowledge repositories: {}", repositories);
    }

    /** All configured repositories in configuration order, available or not. */
    public List<KnowledgeRepository> getRepositories() {
        return repositories;
    }

    /** True if a repository with this name is configured (available or not). */
    public boolean hasRepository(String name) {
        return repositories.stream().anyMatch(r -> r.name().equals(name));
    }

    /** The repository a portable document path belongs to, from its prefix. */
    public Optional<String> repositoryOf(String path) {
        if (path == null) {
            return Optional.empty();
        }
        String p = path.replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        int slash = p.indexOf('/');
        String prefix = slash < 0 ? p : p.substring(0, slash);
        return hasRepository(prefix) ? Optional.of(prefix) : Optional.empty();
    }

    private List<KnowledgeRepository> available() {
        return repositories.stream().filter(KnowledgeRepository::available).toList();
    }

    /** List all documentation files across all available repositories. */
    public List<DocMeta> listAll() {
        return listAll(null);
    }

    /**
     * List documentation files, optionally of one repository only.
     *
     * @param repository a repository name, or null/blank for all repositories
     */
    public List<DocMeta> listAll(String repository) {
        List<DocMeta> results = new ArrayList<>();
        for (KnowledgeRepository repo : available()) {
            if (StringUtils.hasText(repository) && !repo.name().equals(repository)) continue;
            try (Stream<Path> stream = Files.walk(repo.root())) {
                stream.filter(Files::isRegularFile)
                        .filter(DocumentFileUtils::isDocFile)
                        .forEach(p -> results.add(toMeta(repo, p)));
            } catch (IOException e) {
                log.warn("Failed to walk {}: {}", repo.root(), e.toString());
            }
        }
        results.sort(Comparator.comparing(DocMeta::path));
        return results;
    }

    /**
     * Read the content of a file resolved against the configured repositories.
     *
     * @param relativePath a portable path ({@code <repository>/<path>}), or a path relative to a
     *                     repository root (tried in configuration order)
     * @return the full file content as a string
     * @throws IllegalArgumentException if the path cannot be resolved
     * @throws DomainDocReadException   on I/O failure
     */
    public String readContent(String relativePath) {
        return readResolved(relativePath).content();
    }

    /**
     * Read a document by its current path or, when that does not exist, by a former id listed in
     * some document's {@code aliases} front matter.
     *
     * @param requested a path as accepted by {@link #readContent}, or a former concept id with or
     *                  without {@code .md} and the repository prefix
     * @return the document, its current portable path, and {@code movedFrom} = {@code requested}
     *         when it was found through an alias ({@code null} otherwise)
     * @throws IllegalArgumentException if neither the path nor an alias matches
     */
    public ResolvedDoc readResolved(String requested) {
        Path resolved = resolveAgainstBases(requested);
        String movedFrom = null;
        if (resolved == null) {
            resolved = resolveAlias(requested).orElse(null);
            if (resolved == null) {
                throw new IllegalArgumentException("Document not found in the configured knowledge repositories: " + requested);
            }
            movedFrom = requested;
            log.info("[Docs] '{}' moved to '{}'", requested, relativize(resolved));
        }
        try {
            return new ResolvedDoc(relativize(resolved), Files.readString(resolved, StandardCharsets.UTF_8), movedFrom);
        } catch (IOException e) {
            throw new DomainDocReadException("Failed to read doc: " + requested, e);
        }
    }

    /**
     * Find the document that lists {@code requested} as a former id ({@code aliases} front matter).
     * Scans the files on every call: misses are rare and repositories are small, and no cache can go
     * stale while documents change.
     */
    public Optional<Path> resolveAlias(String requested) {
        String id = conceptId(requested);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        for (Path file : findAllDocFiles()) {
            try {
                Map<String, Object> data = FrontMatter.parse(Files.readString(file, StandardCharsets.UTF_8)).data();
                if (data != null && data.get("aliases") instanceof List<?> aliases
                        && aliases.stream().anyMatch(a -> a instanceof String s && conceptId(s).equals(id))) {
                    return Optional.of(file);
                }
            } catch (IOException e) {
                log.debug("[Docs] Skipping unreadable {} during alias lookup: {}", file, e.toString());
            }
        }
        return Optional.empty();
    }

    /** A path or id reduced to a concept id: no leading slash, repository prefix or {@code .md}. */
    private String conceptId(String pathOrId) {
        String id = pathOrId == null ? "" : pathOrId.trim().replace('\\', '/');
        while (id.startsWith("/")) {
            id = id.substring(1);
        }
        for (KnowledgeRepository repo : repositories) {
            if (id.startsWith(repo.name() + "/")) {
                id = id.substring(repo.name().length() + 1);
                break;
            }
        }
        return id.endsWith(".md") ? id.substring(0, id.length() - 3) : id;
    }

    /**
     * Read a document without its front matter: the YAML block's lines are emptied, so line
     * numbers still match the file.
     */
    public String readBody(String relativePath) {
        return FrontMatter.parse(readContent(relativePath)).blankedContent();
    }

    /**
     * Resolve a path against the available repositories: first as a portable path
     * ({@code <repository>/<path>}), then as a path relative to each repository root in
     * configuration order.
     *
     * @return the resolved path or {@code null} if not found
     */
    public Path resolveAgainstBases(String relative) {
        log.debug("[Docs] resolveAgainstBases called with relative={}", relative);
        String rel = relative.replace('\\', '/');
        for (KnowledgeRepository repo : available()) {
            if (rel.startsWith(repo.name() + "/")) {
                Path p = inside(repo, rel.substring(repo.name().length() + 1));
                if (p != null) {
                    return p;
                }
            }
        }
        for (KnowledgeRepository repo : available()) {
            Path p = inside(repo, rel);
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    /** The regular file at {@code sub} under the repository root, or null (also for paths escaping the root). */
    private static Path inside(KnowledgeRepository repo, String sub) {
        Path p = repo.root().resolve(sub).normalize();
        return p.startsWith(repo.root()) && Files.isRegularFile(p) ? p : null;
    }

    /**
     * Produce a portable path from an absolute path: the repository name, then the path relative to
     * the repository root.
     */
    public String relativize(Path p) {
        log.debug("[Docs] relativize called with path={}", p);
        Path abs = p.toAbsolutePath().normalize();
        for (KnowledgeRepository repo : available()) {
            if (abs.startsWith(repo.root())) {
                return repo.name() + "/" + repo.root().relativize(abs).toString().replace('\\', '/');
            }
        }
        return p.getFileName().toString();
    }

    /** Walk all doc files in all available repositories. */
    public List<Path> findAllDocFiles() {
        List<Path> files = new ArrayList<>();
        for (KnowledgeRepository repo : available()) {
            try (Stream<Path> stream = Files.walk(repo.root())) {
                stream.filter(Files::isRegularFile)
                        .filter(DocumentFileUtils::isDocFile)
                        .forEach(files::add);
            } catch (IOException e) {
                log.warn("Failed to walk {}: {}", repo.root(), e.toString());
            }
        }
        return files;
    }

    // ----- helpers -----

    private DocMeta toMeta(KnowledgeRepository repo, Path file) {
        try {
            String rel = repo.root().relativize(file).toString().replace('\\', '/');
            long size = Files.size(file);
            Instant modified = Files.getLastModifiedTime(file).toInstant();
            String path = repo.name() + "/" + rel;

            // Legacy bold header plus OKF front matter; front matter wins where both exist
            String content = Files.readString(file, StandardCharsets.UTF_8);
            MarkdownParser.DocMetadata legacy = markdownParser.extractMetadata(content);
            FrontMatter frontMatter = FrontMatter.parse(content);
            if (frontMatter.error() != null) {
                log.debug("[Docs] Unparseable front matter in {}: {}", path, frontMatter.error());
            }
            OkfMetadata okf = OkfMetadata.derive(frontMatter, legacy, Instant.now());

            return new DocMeta(path, file.getFileName().toString(), size, modified.toString(),
                okf.version(), okf.status(), legacy.lastUpdated(), category(legacy, rel),
                !DocumentFileUtils.isReserved(file), okf, repo.name());
        } catch (IOException e) {
            return new DocMeta(file.toString(), file.getFileName().toString(), -1, "",
                null, null, null, null, !DocumentFileUtils.isReserved(file), null, repo.name());
        }
    }

    private static String category(MarkdownParser.DocMetadata legacy, String rel) {
        return category(legacy.category(), rel);
    }

    /**
     * A document's category: the legacy bold-header category, else its top-level folder within its
     * repository ({@code concepts}, {@code decisions}, …), null for a file at the root.
     *
     * @param legacyCategory the {@code **Category:**} header value, or null
     * @param relWithinBase  the path relative to its repository root, '/'-separated
     */
    public static String category(String legacyCategory, String relWithinBase) {
        if (StringUtils.hasText(legacyCategory)) {
            return legacyCategory;
        }
        int slash = relWithinBase.indexOf('/');
        return slash > 0 ? relWithinBase.substring(0, slash) : null;
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    // Structured types
    /**
     * A listed document. {@code status} is the OKF status for documents with front matter and the
     * bold-header status otherwise; {@code concept} is false for the OKF reserved files
     * ({@code index.md}, {@code log.md}); {@code okf} carries the full front matter metadata;
     * {@code repository} names the knowledge repository the document belongs to.
     */
    public record DocMeta(String path, String name, long size, String lastModifiedIso,
                          String version, String status, String lastUpdated, String category,
                          boolean concept, OkfMetadata okf, String repository) {}
    public record DocContent(String path, String content, int totalLength, int from, int to) {}

    /**
     * A document read by {@link #readResolved}: its current portable path, its content, and the
     * requested former id when it was found through {@code aliases} ({@code null} otherwise).
     */
    public record ResolvedDoc(String path, String content, String movedFrom) {}

    public static class DomainDocReadException extends RuntimeException {
        public DomainDocReadException(String message, Throwable cause) { super(message, cause); }
    }
}
