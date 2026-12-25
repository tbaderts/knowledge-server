package io.kbserver.docs;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * The link graph of the knowledge base: each document's outgoing markdown links and the
 * documents linking to it ("cited by").
 *
 * <p>Links follow the OKF rules (§6): a target starting with {@code /} is relative to the bundle
 * root, any other target to the linking document; external URLs and pure anchors are ignored, as
 * are links inside code. A link to a folder points at its {@code index.md}. Links to missing files
 * are kept and marked, never an error (consumers must tolerate broken links). The same rules are
 * enforced by {@code tools/okf-check}.
 *
 * <p>Malformed targets such as {@code 100%.md} are kept and marked too, with their text as written.
 * They are broken even if a file with that name exists: the correct link is {@code 100%25.md}.
 *
 * <p>The graph is built on first use and cached until {@link #invalidate()}, which the index
 * rebuild calls; the knowledge base only changes between restarts.
 */
@Slf4j
@Component
public class ConceptLinks {

    /** A resolved link: portable target path (a malformed target as written) and whether that file exists. */
    public record Link(String target, boolean exists) {}

    /** A link while the graph is built. A malformed one has no path: its target is not a document's. */
    private record Resolved(Link link, boolean malformed) {}

    private record Graph(Map<String, List<Link>> outgoing, Map<String, List<String>> backlinks) {}

    private static final Pattern LINK = Pattern.compile("\\[[^\\]]*\\]\\(\\s*<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\s*\\)");
    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:");
    private static final Pattern INLINE_CODE = Pattern.compile("`[^`]*`");

    /** What bytes that are not valid UTF-8 decode to. */
    private static final char REPLACEMENT = '\uFFFD';

    private final DocumentRepository documentRepository;
    private volatile Graph graph;

    public ConceptLinks(DocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    /** Outgoing links of a document, in order of appearance, without duplicates. */
    public List<Link> outgoing(String path) {
        return graph().outgoing().getOrDefault(canonical(path), List.of());
    }

    /** Documents that link to this one, sorted by path. */
    public List<String> backlinks(String path) {
        return graph().backlinks().getOrDefault(canonical(path), List.of());
    }

    /** Drops the cached graph; waits for a build in progress so that build cannot republish stale data. */
    public synchronized void invalidate() {
        graph = null;
    }

    // ----- building -----

    private Graph graph() {
        Graph g = graph;
        if (g == null) {
            synchronized (this) {
                g = graph;
                if (g == null) {
                    g = build();
                    graph = g;
                }
            }
        }
        return g;
    }

    private Graph build() {
        Map<String, List<Link>> outgoing = new TreeMap<>();
        Map<String, TreeSet<String>> backlinks = new TreeMap<>();
        for (Path file : documentRepository.findAllDocFiles()) {
            String path = documentRepository.relativize(file);
            Set<Resolved> links;
            try {
                links = linksOf(path);
            } catch (RuntimeException e) {
                log.warn("[Links] Leaving {} out of the link graph: its links cannot be worked out", path, e);
                continue;
            }
            outgoing.put(path, links.stream().map(Resolved::link).toList());
            if (DocumentFileUtils.isReserved(file)) {
                continue; // index.md / log.md navigate; they do not cite
            }
            for (Resolved resolved : links) {
                if (!resolved.malformed()) {
                    backlinks.computeIfAbsent(resolved.link().target(), t -> new TreeSet<>()).add(path);
                }
            }
        }
        Map<String, List<String>> back = new TreeMap<>();
        backlinks.forEach((target, sources) -> back.put(target, List.copyOf(sources)));
        log.info("[Links] Link graph built: {} documents, {} linked targets", outgoing.size(), back.size());
        return new Graph(outgoing, back);
    }

    /** The links of one document, in order of appearance, without duplicates and links to itself. */
    private Set<Resolved> linksOf(String path) {
        Set<Resolved> links = new LinkedHashSet<>();
        for (String target : linkTargets(documentRepository.readBody(path))) {
            Resolved resolved = resolve(path, target);
            if (resolved != null && (resolved.malformed() || !resolved.link().target().equals(path))) {
                links.add(resolved);
            }
        }
        return links;
    }

    /** Markdown link targets outside fenced code blocks and inline code spans. */
    static List<String> linkTargets(String body) {
        List<String> targets = new ArrayList<>();
        boolean inFence = false;
        for (String line : body.split("\n")) {
            if (MarkdownParser.isFence(line.trim())) {
                inFence = !inFence;
                continue;
            }
            if (inFence) {
                continue;
            }
            Matcher m = LINK.matcher(INLINE_CODE.matcher(line).replaceAll(""));
            while (m.find()) {
                targets.add(m.group(1));
            }
        }
        return targets;
    }

    /**
     * Resolves a link target against the linking document's portable path
     * ({@code <base>/dir/doc.md}); returns null for external links and pure anchors.
     *
     * <p>Like {@code tools/okf-check}: any existing file is a valid target, a folder resolves to its
     * {@code index.md}, and a link that leaves the bundle is broken (kept with its normalised path).
     * A target that is not a possible path is broken too, and kept as written.
     */
    private Resolved resolve(String fromPath, String target) {
        if (SCHEME.matcher(target).find() || target.startsWith("#")) {
            return null;
        }
        String base = fromPath.contains("/") ? fromPath.substring(0, fromPath.indexOf('/')) : "";
        String path;
        Path resolved;
        try {
            path = decode(target.replaceAll("[#?].*$", ""));
            if (path.isEmpty()) {
                return null;
            }
            resolved = path.startsWith("/")
                    ? Path.of(base, path.substring(1))
                    : Path.of(fromPath).getParent().resolve(path);
        } catch (IllegalArgumentException e) { // includes InvalidPathException
            log.debug("[Links] Malformed link target '{}' in {}: {}", target, fromPath, e.getMessage());
            return new Resolved(new Link(target, false), true);
        }
        String portable = resolved.normalize().toString().replace('\\', '/');
        if (!portable.startsWith(base + "/")) {
            return found(portable, false);
        }
        if (!path.endsWith("/") && exists(portable)) {
            return found(portable, true);
        }
        if (path.endsWith("/") || !portable.endsWith(".md")) {
            String index = portable + "/index.md";
            return found(index, exists(index));
        }
        return found(portable, false);
    }

    private static Resolved found(String path, boolean exists) {
        return new Resolved(new Link(path, exists), false);
    }

    /**
     * Decodes the percent escapes of a link target; a {@code +} is a plus sign.
     *
     * <p>Invalid UTF-8 is recognised by the replacement character in the result, so an escaped
     * U+FFFD ({@code %EF%BF%BD}) counts as invalid too. No sensible file name contains it.
     *
     * @throws IllegalArgumentException if an escape is malformed or does not decode to text
     */
    private static String decode(String path) {
        String decoded = StringUtils.uriDecode(path, StandardCharsets.UTF_8);
        if (decoded.indexOf(REPLACEMENT) >= 0 && path.indexOf(REPLACEMENT) < 0) {
            throw new IllegalArgumentException("Escapes are not valid UTF-8: " + path);
        }
        return decoded;
    }

    /** True if the path names an existing file of any kind inside a configured repository. */
    private boolean exists(String portablePath) {
        return documentRepository.fileExists(portablePath);
    }

    /** Accepts paths with or without the base-directory prefix. */
    private String canonical(String path) {
        Path resolved = documentRepository.resolveAgainstBases(path);
        return resolved == null ? path : documentRepository.relativize(resolved);
    }
}
