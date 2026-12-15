package io.kbserver.chat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The sources of one chat answer: the documents its tool calls found or read, de-duplicated, in
 * first-seen order. Only tool results count, never the model's own text, and only paths of
 * documents the repositories hold, so a path the model invented or one escaping a repository is
 * never listed.
 *
 * <ul>
 *   <li>{@code searchKnowledgeBase}, {@code getRelatedKnowledge}: every document path in the result;</li>
 *   <li>{@code readKnowledgeBase}: the document read (its current path when read under a former one),
 *       not the documents it links to; nothing when the read failed;</li>
 *   <li>other tools (the overview lists every document): nothing.</li>
 * </ul>
 */
public final class ChatSources {

    /** A document path in tool output, up to {@code .md}; an anchor after it is not part of it. */
    private static final Pattern PATH = Pattern.compile("[^\\s`'\"()<>\\[\\]]+?\\.mdx?(?=[#\\s`'\")<>\\]]|$)");
    /** The heading a successful read starts its document with: {@code ## `<path>`}. */
    private static final Pattern READ_HEADING = Pattern.compile("^## `([^`]+)`", Pattern.MULTILINE);

    private final Set<String> knownPaths;
    private final Set<String> sources = new LinkedHashSet<>();

    public ChatSources(Set<String> knownPaths) {
        this.knownPaths = knownPaths;
    }

    /** Takes note of one tool call: its name, arguments and the result the model got. */
    public void record(String tool, Map<String, ?> arguments, String result) {
        if (result == null) {
            return;
        }
        switch (tool) {
            case "searchKnowledgeBase", "getRelatedKnowledge" -> {
                Matcher m = PATH.matcher(result);
                while (m.find()) {
                    add(m.group());
                }
            }
            case "readKnowledgeBase" -> {
                if (result.strip().startsWith("Error")) {
                    return;
                }
                Matcher heading = READ_HEADING.matcher(result);
                if (!(heading.find() && add(heading.group(1)))) {
                    Object path = arguments == null ? null : arguments.get("path");
                    if (path != null) {
                        add(path.toString());
                    }
                }
            }
            default -> {
                // the overview and anything else do not make a document a source
            }
        }
    }

    /** The sources so far. */
    public List<String> list() {
        return new ArrayList<>(sources);
    }

    private boolean add(String raw) {
        String path = raw.strip().replace('\\', '/');
        int hash = path.indexOf('#');
        if (hash >= 0) {
            path = path.substring(0, hash);
        }
        if (!knownPaths.contains(path)) {
            return false;
        }
        sources.add(path);
        return true;
    }
}
