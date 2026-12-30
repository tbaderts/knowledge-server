package io.kbserver.docs;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import io.kbserver.docs.DocumentRepository.DocMeta;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * The typed relations between documents, declared in front matter:
 *
 * <pre>
 * id: loan-lifecycle
 * names: [Loans, Borrowing]
 * relations:
 *   dependsOn: [catalogue, membership]
 * </pre>
 *
 * <p>Relation names and document types are whatever the knowledge repositories use; the server
 * gives none of them a meaning. A target is a document path, a front matter {@code id} or one of a
 * document's {@code names}. Targets that match no document are kept and marked unresolved, never
 * an error.
 *
 * <p>Like {@link ConceptLinks}, the graph is built on first use and cached until
 * {@link #invalidate()}, which the index rebuild calls.
 */
@Slf4j
@Component
public class ConceptRelations {

    /** The furthest a {@link #walk} follows relations. */
    public static final int MAX_DEPTH = 3;

    public enum Direction { OUTGOING, INCOMING }

    /** A document as a relation endpoint. */
    public record Entity(String path, String repository, String id, List<String> names,
                         String title, String type, String status) {}

    /** One declared relation; {@code target} is null when {@code targetText} matched no document. */
    public record Relation(String name, String source, String target, String targetText) {
        public boolean resolved() {
            return target != null;
        }
    }

    /**
     * The result of looking a document up: the entity, or null with the candidates when several
     * documents share the id or name, or null without candidates when nothing matches.
     */
    public record Lookup(Entity entity, List<Entity> candidates) {}

    /**
     * One entry of a walk: a document reached over {@code relation} at {@code distance} steps,
     * coming from {@code via} (null at distance 1), or an unresolved target ({@code entity} null).
     */
    public record Related(String relation, Direction direction, Entity entity, String unresolvedText,
                          int distance, String via) {}

    private record Graph(Map<String, Entity> entities,
                         Map<String, List<Entity>> byId,
                         Map<String, List<Entity>> byName,
                         Map<String, List<Relation>> outgoing,
                         Map<String, List<Relation>> incoming) {}

    private final DocumentRepository documentRepository;
    private final RelationProperties relationProperties;
    private volatile Graph graph;

    /** Reads the {@code relations} block only. */
    public ConceptRelations(DocumentRepository documentRepository) {
        this(documentRepository, RelationProperties.none());
    }

    /** Also reads the configured front matter keys as relations. */
    @Autowired
    public ConceptRelations(DocumentRepository documentRepository, RelationProperties relationProperties) {
        this.documentRepository = documentRepository;
        this.relationProperties = relationProperties;
    }

    /** The document at this path, as a relation endpoint. */
    public Optional<Entity> entity(String path) {
        Graph g = graph();
        return Optional.ofNullable(g.entities().get(canonical(g, path)));
    }

    /** Relations declared by a document, in the order they are written. */
    public List<Relation> outgoing(String path) {
        Graph g = graph();
        return g.outgoing().getOrDefault(canonical(g, path), List.of());
    }

    /** Relations of other documents that point at this one, sorted by relation name, then source. */
    public List<Relation> incoming(String path) {
        Graph g = graph();
        return g.incoming().getOrDefault(canonical(g, path), List.of());
    }

    /** Finds a document by path, then by id, then by name (ids and names ignore case). */
    public Lookup lookup(String reference) {
        Graph g = graph();
        String ref = reference == null ? "" : reference.strip();
        if (ref.isEmpty()) {
            return new Lookup(null, List.of());
        }
        for (String candidate : List.of(ref, ref + ".md")) {
            Entity byPath = g.entities().get(canonical(g, candidate));
            if (byPath != null) {
                return new Lookup(byPath, List.of());
            }
        }
        String key = key(ref);
        for (Map<String, List<Entity>> index : List.of(g.byId(), g.byName())) {
            List<Entity> matches = index.getOrDefault(key, List.of());
            if (matches.size() == 1) {
                return new Lookup(matches.getFirst(), List.of());
            }
            if (!matches.isEmpty()) {
                return new Lookup(null, matches);
            }
        }
        return new Lookup(null, List.of());
    }

    /**
     * Follows relations from a document in one direction, breadth first, up to {@code depth} steps
     * (1 to {@link #MAX_DEPTH}).
     *
     * <p>A document is listed at its shortest distance only, once per relation name that reaches
     * it there; the start document is never listed, so cycles end. Unresolved targets are listed
     * for the start document's own outgoing relations.
     *
     * @param relationName follow only relations with this name (ignoring case), or null for all
     */
    public List<Related> walk(String path, Direction direction, String relationName, int depth) {
        Graph g = graph();
        String start = canonical(g, path);
        Map<String, List<Relation>> edges = direction == Direction.OUTGOING ? g.outgoing() : g.incoming();
        int maxDistance = Math.clamp(depth, 1, MAX_DEPTH);

        List<Related> result = new ArrayList<>();
        Set<String> visited = new HashSet<>(Set.of(start));
        List<String> frontier = List.of(start);
        for (int distance = 1; distance <= maxDistance && !frontier.isEmpty(); distance++) {
            Set<String> listedHere = new HashSet<>();
            List<String> next = new ArrayList<>();
            for (String current : frontier) {
                for (Relation relation : edges.getOrDefault(current, List.of())) {
                    if (relationName != null && !relation.name().equalsIgnoreCase(relationName)) {
                        continue;
                    }
                    if (!relation.resolved()) {
                        if (distance == 1) {
                            result.add(new Related(relation.name(), direction, null, relation.targetText(), 1, null));
                        }
                        continue;
                    }
                    String other = direction == Direction.OUTGOING ? relation.target() : relation.source();
                    if (visited.contains(other) || !listedHere.add(key(relation.name()) + '\n' + other)) {
                        continue;
                    }
                    result.add(new Related(relation.name(), direction, g.entities().get(other), null,
                            distance, distance == 1 ? null : current));
                    if (!next.contains(other)) {
                        next.add(other);
                    }
                }
            }
            visited.addAll(next);
            frontier = next;
        }
        return result;
    }

    /**
     * The paths of a document and of the documents related to it, in both directions and over all
     * relation names, up to {@code depth} steps (1 to {@link #MAX_DEPTH}): what a search with
     * {@code relatedTo} covers.
     */
    public Set<String> scope(String path, int depth) {
        Set<String> scope = new LinkedHashSet<>();
        scope.add(path);
        for (Direction direction : Direction.values()) {
            for (Related related : walk(path, direction, null, depth)) {
                if (related.entity() != null) {
                    scope.add(related.entity().path());
                }
            }
        }
        return scope;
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
        Map<String, Entity> entities = new TreeMap<>();
        // per document: (relation name, target or targets as written), in the order they are listed
        Map<String, List<Map.Entry<String, Object>>> declared = new LinkedHashMap<>();
        for (DocMeta doc : documentRepository.listAll()) {
            if (!doc.concept()) {
                continue; // index.md / log.md navigate; they are not things to relate
            }
            Map<String, Object> frontMatter = null;
            try {
                frontMatter = FrontMatter.parse(documentRepository.readContent(doc.path())).data();
            } catch (RuntimeException e) {
                log.debug("[Relations] Cannot read {}: {}", doc.path(), e.getMessage());
            }
            OkfMetadata okf = doc.okf();
            entities.put(doc.path(), new Entity(doc.path(), doc.repository(),
                    okf == null ? null : okf.id(),
                    frontMatter == null ? List.of() : texts(frontMatter.get("names")),
                    okf == null ? null : okf.title(),
                    okf == null ? null : okf.type(),
                    doc.status()));
            if (frontMatter == null) {
                continue;
            }
            List<Map.Entry<String, Object>> pairs = new ArrayList<>();
            Object relations = frontMatter.get("relations");
            if (relations instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> relation : map.entrySet()) {
                    String name = text(relation.getKey());
                    if (name != null && relation.getValue() != null) {
                        pairs.add(Map.entry(name, relation.getValue()));
                    }
                }
            } else if (relations != null) {
                log.debug("[Relations] 'relations' of {} is not a mapping; ignored", doc.path());
            }
            // configured keys: the key is the relation name, its value the target or targets
            for (String key : relationProperties.keys()) {
                Object value = frontMatter.get(key);
                if (value != null) {
                    pairs.add(Map.entry(key, value));
                }
            }
            if (!pairs.isEmpty()) {
                declared.put(doc.path(), pairs);
            }
        }

        Map<String, List<Entity>> byId = new TreeMap<>();
        Map<String, List<Entity>> byName = new TreeMap<>();
        for (Entity entity : entities.values()) {
            if (entity.id() != null) {
                byId.computeIfAbsent(key(entity.id()), k -> new ArrayList<>()).add(entity);
            }
            for (String name : new HashSet<>(entity.names().stream().map(ConceptRelations::key).toList())) {
                byName.computeIfAbsent(name, k -> new ArrayList<>()).add(entity);
            }
        }

        Map<String, List<Relation>> outgoing = new TreeMap<>();
        Map<String, List<Relation>> incoming = new TreeMap<>();
        int total = 0;
        int unresolved = 0;
        for (Map.Entry<String, List<Map.Entry<String, Object>>> entry : declared.entrySet()) {
            Entity source = entities.get(entry.getKey());
            List<Relation> relations = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Map.Entry<String, Object> relation : entry.getValue()) {
                String name = relation.getKey();
                for (String targetText : texts(relation.getValue())) {
                    Entity target = resolveTarget(targetText, source, entities, byId, byName);
                    if (target != null && target.path().equals(source.path())) {
                        continue;
                    }
                    if (!seen.add(name + '\n' + (target == null ? '?' + targetText : target.path()))) {
                        continue;
                    }
                    relations.add(new Relation(name, source.path(), target == null ? null : target.path(), targetText));
                }
            }
            if (relations.isEmpty()) {
                continue;
            }
            outgoing.put(source.path(), List.copyOf(relations));
            for (Relation relation : relations) {
                total++;
                if (relation.resolved()) {
                    incoming.computeIfAbsent(relation.target(), t -> new ArrayList<>()).add(relation);
                } else {
                    unresolved++;
                }
            }
        }
        incoming.replaceAll((target, relations) -> relations.stream()
                .sorted(Comparator.comparing(Relation::name).thenComparing(Relation::source))
                .toList());
        log.info("[Relations] Relation graph built: {} documents, {} relations, {} unresolved, {} configured relation keys",
                entities.size(), total, unresolved, relationProperties.keys().size());
        return new Graph(entities, byId, byName, outgoing, incoming);
    }

    /**
     * Resolves a relation target written in {@code source}: a path, then an id, then a name. Only
     * the known documents are matched, so a target can never reach outside the repositories.
     */
    private static Entity resolveTarget(String targetText, Entity source, Map<String, Entity> entities,
                                        Map<String, List<Entity>> byId, Map<String, List<Entity>> byName) {
        String ref = targetText.replace('\\', '/');
        List<String> paths = new ArrayList<>();
        paths.add(ref);
        if (ref.startsWith("/")) {
            paths.add(source.repository() + ref); // relative to the repository root
        } else {
            int folderEnd = source.path().lastIndexOf('/');
            paths.add(normalize(source.path().substring(0, folderEnd + 1) + ref)); // relative to the document
        }
        for (String path : paths) {
            if (path == null) {
                continue;
            }
            Entity entity = entities.containsKey(path) ? entities.get(path) : entities.get(path + ".md");
            if (entity != null) {
                return entity;
            }
        }
        for (Map<String, List<Entity>> index : List.of(byId, byName)) {
            List<Entity> matches = index.getOrDefault(key(ref), List.of());
            List<Entity> own = matches.stream().filter(e -> e.repository().equals(source.repository())).toList();
            if (own.size() == 1) {
                return own.getFirst();
            }
            if (matches.size() == 1) {
                return matches.getFirst();
            }
        }
        return null;
    }

    /** Resolves {@code .} and {@code ..} segments of a '/'-separated path; null when it climbs above the top. */
    private static String normalize(String path) {
        Deque<String> segments = new ArrayDeque<>();
        for (String segment : path.split("/")) {
            if (segment.isEmpty() || segment.equals(".")) {
                continue;
            }
            if (segment.equals("..")) {
                if (segments.isEmpty()) {
                    return null;
                }
                segments.removeLast();
            } else {
                segments.addLast(segment);
            }
        }
        return String.join("/", segments);
    }

    /** The path of a known document for a path given with or without its repository prefix. */
    private String canonical(Graph g, String path) {
        if (path == null) {
            return "";
        }
        String portable = path.strip().replace('\\', '/');
        if (g.entities().containsKey(portable)) {
            return portable;
        }
        try {
            Path resolved = documentRepository.resolveAgainstBases(portable);
            if (resolved == null) {
                return portable;
            }
            String found = documentRepository.relativize(resolved);
            if (g.entities().containsKey(found)) {
                return found;
            }
            // A file system that ignores case finds the file under the path as typed; the documents
            // are known under the path as it is written on disk
            List<String> sameIgnoringCase = g.entities().keySet().stream()
                    .filter(known -> known.equalsIgnoreCase(found)).toList();
            return sameIgnoringCase.size() == 1 ? sameIgnoringCase.getFirst() : found;
        } catch (RuntimeException notAPath) {
            return portable; // characters no file name has: an id or a name, not a path
        }
    }

    private static String key(String idOrName) {
        return idOrName.strip().toLowerCase(Locale.ROOT);
    }

    /** One scalar or a list of scalars as texts; mappings and nested lists are skipped. */
    private static List<String> texts(Object value) {
        List<?> values = value instanceof List<?> list ? list : value == null ? List.of() : List.of(value);
        return values.stream().map(ConceptRelations::text).filter(Objects::nonNull).toList();
    }

    private static String text(Object value) {
        if (value == null || value instanceof Map<?, ?> || value instanceof List<?>) {
            return null;
        }
        String s = String.valueOf(value).strip();
        return s.isEmpty() ? null : s;
    }
}
