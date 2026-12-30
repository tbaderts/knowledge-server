package io.kbserver.index;

import java.util.List;
import java.util.Optional;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Builds fully wired index components for tests, with embeddings disabled
 * (BM25-only) so no Ollama instance is required.
 */
public final class IndexTestSupport {

    private IndexTestSupport() {
    }

    public static KnowledgeIndexProperties bm25OnlyProperties() {
        KnowledgeIndexProperties properties = new KnowledgeIndexProperties();
        properties.getEmbeddings().setEnabled(false);
        return properties;
    }

    public static EmbeddingService disabledEmbeddings(KnowledgeIndexProperties properties) {
        return embeddings(properties, null);
    }

    /** The service over the given model; {@code null} means that no model exists. */
    static EmbeddingService embeddings(KnowledgeIndexProperties properties, EmbeddingModel model) {
        return embeddings(properties, model, "test-model");
    }

    static EmbeddingService embeddings(KnowledgeIndexProperties properties, EmbeddingModel model, String ollamaModel) {
        return new EmbeddingService(modelProvider(model), properties, ollamaModel);
    }

    /** Embeddings that keep the texts of the pages in {@code sent}. */
    static EmbeddingService recordingEmbeddings(KnowledgeIndexProperties properties, List<String> sent) {
        return new EmbeddingService(modelProvider(null), properties, "stub") {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public Optional<List<float[]>> embedDocuments(List<String> texts) {
                sent.addAll(texts);
                return Optional.of(texts.stream().map(EmbeddingStubs::vector).toList());
            }

            @Override
            public Optional<float[]> embedQuery(String query) {
                return Optional.of(EmbeddingStubs.vector(query));
            }
        };
    }

    static ObjectProvider<EmbeddingModel> modelProvider(EmbeddingModel model) {
        return new ObjectProvider<>() {
            @Override
            public EmbeddingModel getObject(Object... args) {
                return getObject();
            }

            @Override
            public EmbeddingModel getObject() {
                if (model == null) {
                    throw new UnsupportedOperationException("no embedding model in tests");
                }
                return model;
            }

            @Override
            public EmbeddingModel getIfAvailable() {
                return model;
            }
        };
    }

    /** Index with production chunking defaults (used by the retrieval eval). */
    public static KnowledgeIndexService buildIndex(String docPaths) {
        return buildIndex(docPaths, bm25OnlyProperties());
    }

    public static KnowledgeIndexService buildIndex(String docPaths, KnowledgeIndexProperties properties) {
        return buildIndex(docPaths, properties, disabledEmbeddings(properties));
    }

    static KnowledgeIndexService buildIndex(String docPaths, KnowledgeIndexProperties properties,
                                            EmbeddingService embeddings) {
        DocumentRepository repository = new DocumentRepository(
                io.kbserver.docs.RepositoryProperties.of(docPaths), new MarkdownParser());
        return buildIndex(repository, properties, embeddings, new ConceptRelations(repository));
    }

    static KnowledgeIndexService buildIndex(DocumentRepository repository, KnowledgeIndexProperties properties,
                                            EmbeddingService embeddings, ConceptRelations relations) {
        KnowledgeIndexService index = new KnowledgeIndexService(
                repository, new SectionChunker(new MarkdownParser(), properties), embeddings,
                new ConceptLinks(repository), relations);
        index.rebuild();
        return index;
    }
}
