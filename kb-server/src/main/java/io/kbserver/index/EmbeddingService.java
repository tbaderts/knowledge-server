package io.kbserver.index;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

/**
 * Embeddings for the knowledge index, via the one {@link EmbeddingModel} that
 * {@link EmbeddingProviderEnvironment} selected: Ollama (local) or OpenRouter (hosted).
 *
 * Responsibilities:
 * <ul>
 *   <li>Applies the model-specific instruction prefixes (query vs document) —
 *       retrieval-tuned models like nomic-embed-text and mxbai-embed-large are
 *       trained with them and underperform without.</li>
 *   <li>Caches document embeddings on disk keyed by content hash, so restarts
 *       only embed new or changed sections (incremental indexing).</li>
 *   <li>Degrades gracefully: if the provider is unreachable or disabled, the index
 *       falls back to BM25-only and search keeps working.</li>
 * </ul>
 */
@Slf4j
@Service
public class EmbeddingService {

    /** How long embedding stays disabled after a failure before retrying. */
    private static final long UNAVAILABLE_RETRY_NANOS = java.time.Duration.ofMinutes(5).toNanos();

    /** A run ends after this many batches in a row without a single vector: an outage must not hold up the index. */
    private static final int MAX_FAILURES_IN_A_ROW = 3;

    /** Lucene's limit for a vector field: a longer vector would make the whole index fail. */
    private static final int MAX_DIMENSIONS = 1024;

    /** The query instruction that mxbai-embed-large, Ollama's default model here, was trained with. */
    private static final String MXBAI = "mxbai-embed-large";
    private static final String MXBAI_QUERY_PREFIX = "Represent this sentence for searching relevant passages: ";

    private final ObjectProvider<EmbeddingModel> embeddingModelProvider;
    private final KnowledgeIndexProperties properties;
    private final boolean openRouter;
    private final String modelName;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Map<String, float[]> cache = new HashMap<>();
    private boolean cacheDirty = false;
    private volatile long unavailableSinceNanos = -1;
    private volatile int dimensions = 0;

    public EmbeddingService(ObjectProvider<EmbeddingModel> embeddingModelProvider,
                            KnowledgeIndexProperties properties,
                            @Value("${spring.ai.ollama.embedding.options.model:unknown}") String ollamaModel) {
        this.embeddingModelProvider = embeddingModelProvider;
        this.properties = properties;
        KnowledgeIndexProperties.Embeddings embeddings = properties.getEmbeddings();
        // The model that exists decides, not the setting: a deployment may have selected it itself
        // (spring.ai.model.embedding), and vectors must be cached under the name of their model.
        EmbeddingModel model = embeddings.isEnabled() ? embeddingModelProvider.getIfAvailable() : null;
        this.openRouter = model instanceof OpenRouterEmbeddingModel;
        this.modelName = openRouter ? embeddings.openRouterModel() : ollamaModel;
        if (embeddings.isEnabled() && model == null) {
            warnWhy(embeddings);
        }
    }

    private static void warnWhy(KnowledgeIndexProperties.Embeddings embeddings) {
        String provider = EmbeddingProviderEnvironment.provider(embeddings.getProvider());
        switch (provider) {
            case EmbeddingProviderEnvironment.OPENROUTER ->
                    log.warn("[Index] No OpenRouter API key: set OPENROUTER_API_KEY. Search is keyword only.");
            case EmbeddingProviderEnvironment.OLLAMA ->
                    log.warn("[Index] No embedding model is available. Search is keyword only.");
            default ->
                    log.warn("[Index] Unknown embedding provider '{}': use ollama or openrouter. Search is keyword only.", provider);
        }
    }

    /** The configured query prefix, else the instruction of mxbai-embed-large for that model and none for others. */
    private String queryPrefix() {
        String configured = properties.getEmbeddings().getQueryPrefix();
        if (configured != null) {
            return configured;
        }
        return modelName.equals(MXBAI) || modelName.startsWith(MXBAI + ":") ? MXBAI_QUERY_PREFIX : "";
    }

    /**
     * The vector if the index can hold it, else {@code null}: Lucene would fail on it and take keyword
     * search down too.
     */
    private float[] usable(float[] vector) {
        if (vector.length > MAX_DIMENSIONS) {
            throw new EmbeddingRejectedException("model '" + modelName + "' returns " + vector.length
                    + " dimensions, the index holds at most " + MAX_DIMENSIONS);
        }
        double squares = 0;
        for (float v : vector) {
            squares += (double) v * v;
        }
        if (!(squares > 0) || Double.isInfinite(squares) || (dimensions != 0 && vector.length != dimensions)) {
            log.warn("[Index] Model '{}' returned an unusable vector ({} dimensions); its text is BM25-only.",
                    modelName, vector.length);
            return null;
        }
        dimensions = vector.length;
        return vector;
    }

    /**
     * Fills in the vector of each text of the batch and leaves {@code null} where there is none. A refused
     * batch is sent again text by text. On another failure, the vectors received before it are kept.
     */
    private void embedBatch(EmbeddingModel model, List<String> batch, float[][] vectors) {
        try {
            List<float[]> answer = model.embed(batch);
            for (int i = 0; i < Math.min(vectors.length, answer.size()); i++) {
                vectors[i] = usable(answer.get(i));
            }
            return;
        } catch (RefusedTextsException e) {
            if (batch.size() == 1) {
                throw e;
            }
        }
        RefusedTextsException refused = null;
        for (int i = 0; i < vectors.length; i++) {
            try {
                vectors[i] = usable(model.embed(batch.get(i)));
            } catch (RefusedTextsException e) {
                refused = e;
            }
        }
        if (refused != null) {
            throw refused;
        }
    }

    public boolean isEnabled() {
        if (!properties.getEmbeddings().isEnabled()
                || embeddingModelProvider.getIfAvailable() == null) {
            return false;
        }
        long since = unavailableSinceNanos;
        if (since < 0) {
            return true;
        }
        // Time-boxed latch: retry after the cooldown so a transient provider
        // hiccup does not disable semantic search for the process lifetime.
        if (System.nanoTime() - since >= UNAVAILABLE_RETRY_NANOS) {
            unavailableSinceNanos = -1;
            log.info("[Index] Retrying embeddings after cooldown.");
            return true;
        }
        return false;
    }

    private void markUnavailable() {
        unavailableSinceNanos = System.nanoTime();
    }

    public String getModelName() {
        return modelName;
    }

    /**
     * Embed document chunks, serving unchanged chunks from the disk cache.
     *
     * Chunks whose embedding fails keep a {@code null} vector and are indexed
     * for BM25 only — a single failed batch no longer poisons the whole
     * index. Successfully embedded chunks are still cached.
     *
     * @return embeddings parallel to {@code texts} (may contain nulls), or
     *         empty if embeddings are disabled/unavailable
     */
    public Optional<List<float[]>> embedDocuments(List<String> texts) {
        if (!isEnabled()) return Optional.empty();
        loadCacheIfNeeded();

        String prefix = properties.getEmbeddings().getDocumentPrefix();
        List<float[]> result = new ArrayList<>(texts.size());
        List<Integer> missingIndexes = new ArrayList<>();
        List<String> missingKeys = new ArrayList<>();

        for (String text : texts) {
            String key = cacheKey(prefix, text);
            float[] cached = cache.get(key);
            if (cached != null && cached.length > MAX_DIMENSIONS) {
                cached = null; // from a version that did not check: the index would fail on it
            }
            result.add(cached); // may be null, filled below
            if (cached != null) {
                dimensions = cached.length;
            }
            if (cached == null) {
                missingIndexes.add(result.size() - 1);
                missingKeys.add(key);
            }
        }

        if (!missingIndexes.isEmpty()) {
            log.info("[Index] Embedding {} new/changed chunks ({} from cache) with model '{}'",
                    missingIndexes.size(), texts.size() - missingIndexes.size(), modelName);
            int batchSize = Math.max(1, properties.getEmbeddings().getBatchSize());
            int failed = 0;
            int failuresInARow = 0;
            EmbeddingModel model = embeddingModelProvider.getObject();
            for (int from = 0; from < missingIndexes.size(); from += batchSize) {
                int to = Math.min(from + batchSize, missingIndexes.size());
                List<String> batch = new ArrayList<>();
                for (int i = from; i < to; i++) {
                    batch.add(prefix + texts.get(missingIndexes.get(i)));
                }
                float[][] vectors = new float[batch.size()][];
                Exception failure = null;
                try {
                    embedBatch(model, batch, vectors);
                } catch (Exception e) {
                    failure = e;
                }
                int received = 0;
                for (int i = from; i < to; i++) {
                    float[] vector = vectors[i - from];
                    if (vector != null) {
                        result.set(missingIndexes.get(i), vector);
                        cache.put(missingKeys.get(i), vector);
                        cacheDirty = true;
                        received++;
                    }
                }
                failed += batch.size() - received;
                if (failure != null) {
                    log.warn("[Index] Embedding batch failed ({}); {} chunk(s) will be BM25-only.{}",
                            failure.getMessage(), batch.size() - received, openRouter ? ""
                                    : " Is Ollama running with model '" + modelName + "' pulled?");
                }
                if (received > 0) {
                    failuresInARow = 0;
                    unavailableSinceNanos = -1; // it works again: queries need not wait
                } else {
                    failuresInARow++;
                    if (failure != null && !(failure instanceof RefusedTextsException)) {
                        markUnavailable();
                    }
                }
                if (failure instanceof EmbeddingRejectedException || failuresInARow == MAX_FAILURES_IN_A_ROW) {
                    failed += missingIndexes.size() - to;
                    log.warn("[Index] No more embedding requests until the index is built again.");
                    break;
                }
            }
            if (failed > 0) {
                log.warn("[Index] {} of {} chunks have no embedding (BM25-only).",
                        failed, texts.size());
            }
        }
        saveCacheIfDirty();
        return Optional.of(result);
    }

    /** Embed a search query with the query instruction prefix (not cached). */
    public Optional<float[]> embedQuery(String query) {
        if (query.isBlank() || !isEnabled()) return Optional.empty();
        try {
            EmbeddingModel model = embeddingModelProvider.getObject();
            return Optional.ofNullable(usable(model.embed(queryPrefix() + query)));
        } catch (RefusedTextsException e) {
            log.warn("[Index] Query embedding refused ({}). This search is BM25-only.", e.getMessage());
            return Optional.empty();
        } catch (Exception e) {
            log.warn("[Index] Query embedding failed ({}). Falling back to BM25-only.", e.getMessage());
            markUnavailable();
            return Optional.empty();
        }
    }

    // ----- disk cache -----

    private Path cacheFile() {
        return Paths.get(properties.getCacheDir()).resolve("embedding-cache-" + sanitize(modelName) + ".json");
    }

    private boolean cacheLoaded = false;

    private synchronized void loadCacheIfNeeded() {
        if (cacheLoaded) return;
        cacheLoaded = true;
        Path file = cacheFile();
        if (!Files.exists(file)) return;
        try {
            Map<String, float[]> loaded = objectMapper.readValue(
                    Files.readAllBytes(file), new TypeReference<HashMap<String, float[]>>() {});
            // Prune entries from other models/prefixes: keys carry the model
            // name as a readable prefix, so stale entries (which can never
            // hit) are dropped instead of growing the file unboundedly.
            String modelPrefix = modelName + ":";
            loaded.keySet().removeIf(k -> !k.startsWith(modelPrefix));
            cache.putAll(loaded);
            log.info("[Index] Loaded {} cached embeddings from {}", cache.size(), file);
        } catch (IOException e) {
            log.warn("[Index] Could not read embedding cache {} ({}); re-embedding everything.",
                    file, e.getMessage());
        }
    }

    private synchronized void saveCacheIfDirty() {
        if (!cacheDirty) return;
        Path file = cacheFile();
        try {
            Files.createDirectories(file.getParent());
            objectMapper.writeValue(file.toFile(), cache);
            cacheDirty = false;
            log.debug("[Index] Saved {} embeddings to {}", cache.size(), file);
        } catch (IOException e) {
            log.warn("[Index] Could not persist embedding cache to {}: {}", file, e.getMessage());
        }
    }

    private String cacheKey(String prefix, String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(modelName.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(prefix.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(text.getBytes(StandardCharsets.UTF_8));
            // Readable model prefix lets us prune stale entries on load.
            return modelName + ":" + HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static String sanitize(String name) {
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
