package io.kbserver.kb;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.ConceptRelations.Direction;
import io.kbserver.docs.ConceptRelations.Entity;
import io.kbserver.docs.ConceptRelations.Lookup;
import io.kbserver.docs.ConceptRelations.Related;
import io.kbserver.docs.ConceptRelations.Relation;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * The agent-facing tool for the typed relations between documents ({@link ConceptRelations}):
 * what a document relates to, and what relates to it.
 *
 * <p>Like the other knowledge tools it answers in markdown, cites documents by the path
 * {@code readKnowledgeBase} takes, and reports problems as an {@code Error:} text.
 */
@Slf4j
@Component
public class RelatedKnowledgeTool {

    private final ConceptRelations relations;

    public RelatedKnowledgeTool(ConceptRelations relations) {
        this.relations = relations;
    }

    @Tool(name = "getRelatedKnowledge", resultConverter = PlainTextResultConverter.class, description = """
            List the documents related to one document through the typed relations declared in front matter \
            ('relations: { <name>: [<target>, ...] }'), in both directions: outgoing (declared by the document) \
            and incoming (declared by other documents and pointing at it). \
            'entity' is a document path as returned by the other tools, or a document's front matter 'id', \
            or one of its 'names' (case-insensitive). Relation names are defined by the knowledge repositories, \
            not by the server; call it without filters first to see which exist for a document. \
            Optional filters: relation (one relation name), direction ('outgoing', 'incoming' or 'both', default both), \
            type (document type of the related documents, e.g. 'Guide'). depth (default 1, maximum 3) follows the \
            relations further, in one direction at a time; a document is listed at its shortest distance, \
            once per relation name that reaches it there. \
            Targets that match no document, or several, are listed as unresolved. \
            To read a listed document, pass its path to readKnowledgeBase.""")
    public String getRelatedKnowledge(
            @ToolParam(description = "Document path, id or name")
            String entity,
            @ToolParam(required = false, description = "Only this relation name")
            String relation,
            @ToolParam(required = false, description = "'outgoing', 'incoming' or 'both' (default)")
            String direction,
            @ToolParam(required = false, description = "Only related documents of this type")
            String type,
            @ToolParam(required = false, description = "How many steps to follow, 1 (default) to 3")
            Integer depth) {
        log.info("[MCP] getRelatedKnowledge entity={} relation={} direction={} type={} depth={}",
                entity, relation, direction, type, depth);
        try {
            return related(entity, relation, direction, type, depth);
        } catch (RuntimeException e) {
            log.warn("[MCP] getRelatedKnowledge failed for entity={}: {}", entity, e.toString());
            return "Error: " + (e.getMessage() != null ? e.getMessage() : e.toString());
        }
    }

    private String related(String entity, String relation, String direction, String type, Integer depth) {
        if (!StringUtils.hasText(entity)) {
            return "Error: entity must be provided (a document path, id or name).";
        }
        List<Direction> directions = directions(direction);
        if (directions == null) {
            return "Error: direction must be 'outgoing', 'incoming' or 'both'.";
        }
        String asked = entity.strip();
        Lookup lookup = relations.lookup(asked);
        if (lookup.entity() == null) {
            return lookup.candidates().isEmpty() ? unknown(asked) : ambiguous(asked, lookup.candidates());
        }
        Entity start = lookup.entity();
        String relationName = StringUtils.hasText(relation) ? relation.strip() : null;
        String typeName = StringUtils.hasText(type) ? type.strip() : null;
        int steps = depth == null || depth < 1 ? 1 : Math.min(depth, ConceptRelations.MAX_DEPTH);

        StringBuilder md = new StringBuilder();
        md.append("## Related knowledge: `").append(start.path()).append("`\n");
        String about = describe(start, true);
        if (!about.isEmpty()) {
            md.append(about).append("\n");
        }
        md.append("\n");
        if (depth != null && depth > ConceptRelations.MAX_DEPTH) {
            md.append("_depth limited to ").append(ConceptRelations.MAX_DEPTH).append(" (the maximum)._\n\n");
        }

        boolean any = false;
        for (Direction dir : directions) {
            List<Related> entries = relations.walk(start.path(), dir, relationName, steps).stream()
                    .filter(r -> typeName == null
                            || (r.entity() != null && typeName.equalsIgnoreCase(r.entity().type())))
                    .toList();
            if (entries.isEmpty()) {
                continue;
            }
            any = true;
            md.append("### ").append(dir == Direction.OUTGOING ? "Outgoing" : "Incoming").append("\n");
            Map<String, List<Related>> byRelation = new LinkedHashMap<>();
            for (Related entry : entries) {
                byRelation.computeIfAbsent(entry.relation(), name -> new ArrayList<>()).add(entry);
            }
            for (Map.Entry<String, List<Related>> group : byRelation.entrySet()) {
                md.append("#### ").append(group.getKey()).append("\n");
                for (Related entry : group.getValue()) {
                    md.append(line(entry)).append("\n");
                }
            }
            md.append("\n");
        }

        if (any) {
            md.append("To read a document in full: `readKnowledgeBase(path)`.\n");
            return md.toString();
        }
        List<Relation> outgoing = relations.outgoing(start.path());
        List<Relation> incoming = relations.incoming(start.path());
        if (outgoing.isEmpty() && incoming.isEmpty()) {
            md.append("No relations declared for or pointing at this document.\n");
            return md.toString();
        }
        List<String> filters = new ArrayList<>();
        if (relationName != null) filters.add("relation=" + relationName);
        if (directions.size() == 1) filters.add("direction=" + directions.getFirst().name().toLowerCase(Locale.ROOT));
        if (typeName != null) filters.add("type=" + typeName);
        md.append("No related documents match the filter (").append(String.join(", ", filters)).append(").\n");
        List<String> known = new ArrayList<>();
        known.addAll(counts("outgoing", outgoing));
        known.addAll(counts("incoming", incoming));
        md.append("Relations of this document: ").append(String.join(", ", known)).append("\n");
        return md.toString();
    }

    private static String unknown(String asked) {
        return "Error: no document with path, id or name '" + asked + "'.\n"
                + "Use getKnowledgeBaseOverview() to list the documents.";
    }

    private static String ambiguous(String asked, List<Entity> candidates) {
        StringBuilder md = new StringBuilder();
        md.append("'").append(asked).append("' matches several documents. ")
          .append("Call getRelatedKnowledge again with one of these paths:\n");
        for (Entity candidate : candidates) {
            md.append("- `").append(candidate.path()).append("`");
            String about = describe(candidate, false);
            if (!about.isEmpty()) {
                md.append(" — ").append(about);
            }
            md.append("\n");
        }
        return md.toString();
    }

    /** null/blank or 'both': both directions, outgoing first; null for an unknown value. */
    private static List<Direction> directions(String direction) {
        if (!StringUtils.hasText(direction)) {
            return List.of(Direction.OUTGOING, Direction.INCOMING);
        }
        return switch (direction.strip().toLowerCase(Locale.ROOT)) {
            case "both" -> List.of(Direction.OUTGOING, Direction.INCOMING);
            case "outgoing" -> List.of(Direction.OUTGOING);
            case "incoming" -> List.of(Direction.INCOMING);
            default -> null;
        };
    }

    /** "- `path` — Title · Type · status · distance 2 via `other`", or the unresolved target as written. */
    private static String line(Related entry) {
        if (entry.entity() == null) {
            return "- `" + entry.unresolvedText() + "` (unresolved: no single document has this path, id or name)";
        }
        StringBuilder line = new StringBuilder("- `").append(entry.entity().path()).append("`");
        String about = describe(entry.entity(), false);
        if (!about.isEmpty()) {
            line.append(" — ").append(about);
        }
        if (entry.distance() > 1) {
            line.append(" · distance ").append(entry.distance()).append(" via `").append(entry.via()).append("`");
        }
        return line.toString();
    }

    /** "Title · Type · status", with "Id: … · Names: …" for the document the answer is about. */
    private static String describe(Entity entity, boolean withIdentity) {
        List<String> parts = new ArrayList<>();
        if (entity.title() != null) parts.add(entity.title());
        if (entity.type() != null) parts.add(entity.type());
        if (entity.status() != null) parts.add(entity.status());
        if (withIdentity && entity.id() != null) parts.add("Id: " + entity.id());
        if (withIdentity && !entity.names().isEmpty()) parts.add("Names: " + String.join(", ", entity.names()));
        return String.join(" · ", parts);
    }

    /** "outgoing dependsOn (2)", one per relation name in order of first appearance. */
    private static List<String> counts(String direction, List<Relation> relations) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Relation relation : relations) {
            counts.merge(relation.name(), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .map(e -> direction + " " + e.getKey() + " (" + e.getValue() + ")")
                .toList();
    }
}
