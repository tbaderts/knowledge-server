package io.kbserver.docs;

import java.nio.file.Path;

/**
 * A configured knowledge repository as resolved at startup.
 *
 * @param name      the repository name, the prefix of its document paths
 * @param root      the absolute, normalized directory
 * @param available false when the directory did not exist at startup; such a repository is listed
 *                  but serves no documents
 */
public record KnowledgeRepository(String name, Path root, boolean available) {}
