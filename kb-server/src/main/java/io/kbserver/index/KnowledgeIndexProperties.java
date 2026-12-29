package io.kbserver.index;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;
import lombok.ToString;

/**
 * Configuration for the embedded Lucene knowledge index.
 *
 * <pre>
 * knowledge:
 *   index:
 *     cache-dir: .kb-index
 *     min-section-chars: 200
 *     max-section-chars: 6000
 *     embeddings:
 *       enabled: true
 *       provider: ollama        # ollama | openrouter
 *       model: ""               # empty: the provider's default
 *       query-prefix: "..."     # model-specific instruction prefix for queries; unset: the model's own
 *       document-prefix: ""     # model-specific instruction prefix for documents
 *       batch-size: 16
 *       openrouter:
 *         api-key: ${OPENROUTER_API_KEY:}
 *         data-collection: deny # deny | allow
 * </pre>
 */
@Data
@ConfigurationProperties(prefix = "knowledge.index")
public class KnowledgeIndexProperties {

    /** Directory for the persistent embedding cache (relative to working dir). */
    private String cacheDir = ".kb-index";

    /** Sections shorter than this (in characters) are merged with a neighbor. */
    private int minSectionChars = 200;

    /** Sections longer than this (in characters) are split at paragraph boundaries. */
    private int maxSectionChars = 6000;

    private Embeddings embeddings = new Embeddings();

    @Data
    public static class Embeddings {
        /** Master switch for vector search. BM25 keyword search always works. */
        private boolean enabled = true;

        /** Where vectors come from: {@code ollama} (local) or {@code openrouter} (hosted). */
        private String provider = EmbeddingProviderEnvironment.OLLAMA;

        /** Embedding model, at most 1024 dimensions; empty means the provider's default. */
        private String model = "";

        private OpenRouter openrouter = new OpenRouter();

        /**
         * Instruction prefix prepended to queries before embedding; unset means the
         * instruction of mxbai-embed-large for that model and none for others. Model-specific, e.g. for mxbai-embed-large:
         * "Represent this sentence for searching relevant passages: "
         * or for nomic-embed-text: "search_query: ".
         */
        private String queryPrefix;

        /**
         * Instruction prefix prepended to document chunks before embedding.
         * E.g. for nomic-embed-text: "search_document: " (mxbai uses none).
         */
        private String documentPrefix = "";

        /** The model asked of OpenRouter. */
        String openRouterModel() {
            return model == null || model.isBlank() ? OpenRouter.DEFAULT_MODEL : model.strip();
        }

        /** Number of chunks embedded per request. */
        private int batchSize = 16;
    }

    /** Hosted embeddings through OpenRouter: the indexed text and every search query are sent there. */
    @Data
    public static class OpenRouter {
        static final String DEFAULT_MODEL = "baai/bge-m3";

        private String baseUrl = "https://openrouter.ai/api/v1";

        /** From the environment only; never logged. */
        @ToString.Exclude
        private String apiKey = "";

        /** {@code deny}: only hosts that do not collect data; {@code allow}: any host of the model. */
        private String dataCollection = "deny";
    }
}
