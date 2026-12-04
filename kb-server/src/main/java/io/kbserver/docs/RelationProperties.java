package io.kbserver.docs;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Front matter keys that are read as relations, next to the {@code relations} block
 * ({@code knowledge.relations.keys}). For a document that has such a key, the key is the relation
 * name and its value (one text or a list of texts) names the targets, resolved like the targets of
 * a {@code relations} block. This lets a repository's existing keys serve as relations without
 * stating the same fact twice.
 *
 * <pre>
 * knowledge:
 *   relations:
 *     keys: [partOf, owner]
 * </pre>
 *
 * Environment form: {@code KNOWLEDGE_RELATIONS_KEYS=partOf,owner}. Keys are matched exactly, as
 * they are written in the front matter. Blank entries, duplicates and the keys {@code relations}
 * and {@code names} (in any case; they have their own meaning) are dropped; nothing here fails startup.
 */
@ConfigurationProperties("knowledge.relations")
public record RelationProperties(List<String> keys) {

    private static final Logger log = LoggerFactory.getLogger(RelationProperties.class);

    private static final Set<String> RESERVED = Set.of("relations", "names");

    public RelationProperties {
        Set<String> cleaned = new LinkedHashSet<>();
        if (keys != null) {
            for (String key : keys) {
                String k = key == null ? "" : key.strip();
                if (k.isEmpty()) {
                    continue;
                }
                if (RESERVED.contains(k.toLowerCase(Locale.ROOT))) {
                    log.debug("[Relations] knowledge.relations.keys: '{}' is reserved and ignored", k);
                    continue;
                }
                cleaned.add(k);
            }
        }
        keys = List.copyOf(cleaned);
    }

    /** No configured keys: only the {@code relations} block is read. */
    public static RelationProperties none() {
        return new RelationProperties(List.of());
    }
}
