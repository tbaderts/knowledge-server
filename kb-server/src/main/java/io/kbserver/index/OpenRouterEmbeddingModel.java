package io.kbserver.index;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Embeddings from OpenRouter ({@code POST <base-url>/embeddings}, OpenAI's request shape plus
 * OpenRouter's {@code provider} routing).
 *
 * <p>Exception messages name the HTTP status and never repeat the answer, a header or the original
 * exception's message: any of them could contain the API key.
 */
class OpenRouterEmbeddingModel implements EmbeddingModel {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private final RestClient client;
    private final String apiKey;
    private final String model;
    private final String dataCollection;

    OpenRouterEmbeddingModel(KnowledgeIndexProperties.OpenRouter settings, String model) {
        JdkClientHttpRequestFactory http = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        http.setReadTimeout(READ_TIMEOUT);
        this.client = RestClient.builder().requestFactory(http).baseUrl(settings.getBaseUrl()).build();
        this.apiKey = settings.getApiKey().strip();
        this.model = model;
        this.dataCollection = settings.getDataCollection();
    }

    private record Answer(List<Item> data) {
        private record Item(Integer index, float[] embedding) {
        }
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<String> texts = request.getInstructions();
        float[][] vectors = new float[texts.size()][];
        Answer answer = post(texts);
        if (answer != null && answer.data() != null) {
            for (Answer.Item item : answer.data()) {
                if (item != null && item.index() != null && item.index() >= 0 && item.index() < vectors.length
                        && item.embedding() != null && item.embedding().length > 0) {
                    vectors[item.index()] = item.embedding();
                }
            }
        }
        long received = Arrays.stream(vectors).filter(v -> v != null).count();
        if (received < vectors.length) {
            throw new IllegalStateException(
                    "OpenRouter returned vectors for " + received + " of " + vectors.length + " texts");
        }
        List<Embedding> embeddings = new ArrayList<>();
        for (int i = 0; i < vectors.length; i++) {
            embeddings.add(new Embedding(vectors[i], i));
        }
        return new EmbeddingResponse(embeddings);
    }

    private Answer post(List<String> texts) {
        try {
            return client.post().uri("/embeddings")
                    .headers(h -> h.setBearerAuth(apiKey))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "model", model,
                            "input", texts,
                            "encoding_format", "float",
                            "provider", Map.of("data_collection", dataCollection)))
                    .retrieve()
                    .body(Answer.class);
        } catch (RestClientResponseException e) {
            throw failure(e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new IllegalStateException("OpenRouter is not reachable ("
                    + (e.getCause() == null ? e : e.getCause()).getClass().getSimpleName() + ")");
        } catch (RuntimeException e) {
            throw new IllegalStateException("OpenRouter request failed (" + e.getClass().getSimpleName() + ")");
        }
    }

    private RuntimeException failure(int status) {
        if (status == 400 || status == 413 || status == 422) {
            return new RefusedTextsException("OpenRouter answered HTTP " + status + ": it refuses a text, the model '"
                    + model + "' or data collection '" + dataCollection + "'");
        }
        String hint = switch (status) {
            case 401 -> "check OPENROUTER_API_KEY";
            case 402 -> "the account has no credit";
            case 403 -> "the key may not use this model, or its moderation refused a text";
            case 404 -> "no host serves model '" + model + "' with data collection '" + dataCollection + "'";
            default -> null;
        };
        return hint == null
                ? new IllegalStateException("OpenRouter answered HTTP " + status)
                : new EmbeddingRejectedException("OpenRouter answered HTTP " + status + ": " + hint);
    }

    @Override
    public float[] embed(Document document) {
        return embed(getEmbeddingContent(document));
    }
}
