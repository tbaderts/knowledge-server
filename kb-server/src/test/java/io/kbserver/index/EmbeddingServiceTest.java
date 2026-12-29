package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.kbserver.chat.StubHttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/** What a run of the index asks the provider for, and what it does when the provider fails. */
class EmbeddingServiceTest {

    private static final String SAMPLE = "../examples/sample-knowledge";

    @TempDir
    Path cache;

    private final StubHttpServer server = EmbeddingStubs.openRouter();
    private final KnowledgeIndexProperties properties = new KnowledgeIndexProperties();

    @BeforeEach
    void configure() {
        properties.setCacheDir(cache.toString());
        KnowledgeIndexProperties.Embeddings embeddings = properties.getEmbeddings();
        embeddings.setProvider("openrouter");
        embeddings.setBatchSize(1);
        embeddings.getOpenrouter().setBaseUrl(server.url());
        embeddings.getOpenrouter().setApiKey("or-key");
    }

    @AfterEach
    void stop() {
        server.close();
    }

    /** A new service, as after a restart. */
    private EmbeddingService service() {
        String model = properties.getEmbeddings().getModel();
        return IndexTestSupport.embeddings(properties,
                new OpenRouterEmbeddingModel(properties.getEmbeddings().getOpenrouter(), model.isEmpty() ? "default" : model));
    }

    private static List<String> texts(int count) {
        return IntStream.range(0, count).mapToObj(i -> "text " + (char) ('a' + i)).toList();
    }

    private static List<Boolean> embedded(List<float[]> vectors) {
        return vectors.stream().map(v -> v != null).toList();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 402, 403, 404})
    void aRejectionEndsTheRun(int status) {
        server.handle(EmbeddingStubs.failing(status, "{}"));

        KnowledgeIndexService index = IndexTestSupport.buildIndex(SAMPLE, properties, service());

        assertThat(server.requests).hasSize(1);
        assertThat(index.getStats().vectorSearchEnabled()).isFalse();
        assertThat(index.search("late fees", 5, null, null).hits()).isNotEmpty();
        assertThat(server.requests).as("a search over an index without vectors asks for none").hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aFailedBatchLeavesOnlyItsSectionsWithoutVectors(boolean serverError) {
        AtomicInteger calls = new AtomicInteger();
        server.handle(r -> calls.incrementAndGet() != 2 ? EmbeddingStubs.openRouterAnswer(r)
                : serverError ? EmbeddingStubs.json(500, "{}") : EmbeddingStubs.openRouterAnswer(r, 1));
        EmbeddingService service = service();

        assertThat(embedded(service.embedDocuments(texts(4)).orElseThrow())).containsExactly(true, false, true, true);
        assertThat(service.embedQuery("a")).as("semantic search goes on after a batch that worked").isPresent();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aSectionOfAFailedBatchIsFoundByKeyword(boolean serverError) {
        String phrase = "Returns are always accepted";    // in one section of the sample only
        server.handle(r -> !r.body().contains(phrase) ? EmbeddingStubs.openRouterAnswer(r)
                : serverError ? EmbeddingStubs.json(500, "{}") : EmbeddingStubs.openRouterAnswer(r, 1));

        KnowledgeIndexService index = IndexTestSupport.buildIndex(SAMPLE, properties, service());

        assertThat(index.getStats().vectorSearchEnabled()).isTrue();
        assertThat(index.getStats().chunkCount()).isEqualTo(IndexTestSupport.buildIndex(SAMPLE).getStats().chunkCount());
        assertThat(index.search(phrase, 5, null, null).hits())
                .filteredOn(hit -> hit.text().contains(phrase))
                .singleElement().satisfies(hit -> {
                    assertThat(hit.path()).endsWith("late-fees.md");
                    assertThat(hit.keywordRank()).isNotNull();
                    assertThat(hit.vectorRank()).as("it has no vector").isNull();
                });
    }

    @Test
    void aCachedVectorThatIsTooLongIsAskedForAgain() throws IOException {
        service().embedDocuments(texts(1));
        Path file = cache.resolve("embedding-cache-baai_bge-m3.json");
        ObjectMapper json = new ObjectMapper();
        Map<String, float[]> entries = json.readValue(file.toFile(), new TypeReference<Map<String, float[]>>() {});
        entries.replaceAll((key, vector) -> new float[1025]);
        json.writeValue(file.toFile(), entries);
        server.requests.clear();

        assertThat(service().embedDocuments(texts(1)).orElseThrow()).containsExactly(EmbeddingStubs.vector("text a"));
        assertThat(server.requests).hasSize(1);
    }

    @Test
    void threeFailuresInARowEndTheRun() {
        AtomicInteger calls = new AtomicInteger();
        server.handle(r -> calls.incrementAndGet() == 3 ? EmbeddingStubs.openRouterAnswer(r) : EmbeddingStubs.json(500, "{}"));

        assertThat(embedded(service().embedDocuments(texts(9)).orElseThrow()))
                .containsExactly(false, false, true, false, false, false, false, false, false);
        assertThat(server.requests).as("two failures, a success, three failures").hasSize(6);
    }

    @Test
    void aRestartUsesTheCache() {
        List<float[]> first = service().embedDocuments(texts(3)).orElseThrow();
        server.requests.clear();

        assertThat(service().embedDocuments(texts(3)).orElseThrow()).containsExactlyElementsOf(first);
        assertThat(server.requests).isEmpty();
    }

    @Test
    void anotherModelEmbedsAgain() {
        service().embedDocuments(texts(3));
        server.requests.clear();
        properties.getEmbeddings().setModel("other/model");

        EmbeddingService changed = service();
        changed.embedDocuments(texts(3));

        assertThat(changed.getModelName()).isEqualTo("other/model");
        assertThat(server.requests).hasSize(3)
                .allSatisfy(r -> assertThat(EmbeddingStubs.body(r).path("model").asText()).isEqualTo("other/model"));
    }

    @Test
    void aConfiguredQueryPrefixWinsOverTheProvidersDefault() {
        service().embedQuery("q");
        properties.getEmbeddings().setQueryPrefix("query: ");
        service().embedQuery("q");
        assertThat(server.requests.stream().map(r -> EmbeddingStubs.texts(r).getFirst())).containsExactly("q", "query: q");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "mxbai-embed-large,        null, true",
            "mxbai-embed-large:latest, null, true",
            "mxbai-embed-large,        '',   false",
            "bge-m3,                   null, false",
    })
    void theDefaultQueryPrefixBelongsToTheModel(String model, String configured, boolean instruction) {
        List<String> asked = new ArrayList<>();
        properties.getEmbeddings().setProvider("ollama");
        properties.getEmbeddings().setQueryPrefix(configured);
        IndexTestSupport.embeddings(properties, other(asked, new float[] {1}), model).embedQuery("q");
        assertThat(asked).containsExactly(
                (instruction ? "Represent this sentence for searching relevant passages: " : "") + "q");
    }

    /** A deployment may select the model itself: names and cache follow the model in use. */
    @Test
    void theModelNameIsTheOneInUse() {
        EmbeddingService service = IndexTestSupport.embeddings(properties, other(new ArrayList<>(), new float[] {1}), "bge-m3");
        assertThat(service.getModelName()).isEqualTo("bge-m3");
    }

    @Test
    void batchesWithRefusedTextsDoNotEndTheRun() {
        properties.getEmbeddings().setBatchSize(2);
        List<String> refused = List.of("text a", "text c", "text e", "text g");
        server.handle(r -> EmbeddingStubs.texts(r).stream().anyMatch(refused::contains)
                ? EmbeddingStubs.json(400, "{}") : EmbeddingStubs.openRouterAnswer(r));
        assertThat(embedded(service().embedDocuments(texts(8)).orElseThrow()))
                .containsExactly(false, true, false, true, false, true, false, true);
    }

    @Test
    void aFailureWhileSendingTextByTextKeepsTheVectorsReceived() {
        properties.getEmbeddings().setBatchSize(4);
        server.handle(r -> EmbeddingStubs.texts(r).size() > 1 ? EmbeddingStubs.json(400, "{}")
                : EmbeddingStubs.texts(r).contains("text c") ? EmbeddingStubs.json(429, "{}")
                : EmbeddingStubs.openRouterAnswer(r));
        assertThat(embedded(service().embedDocuments(texts(4)).orElseThrow())).containsExactly(true, true, false, false);
        server.handle(EmbeddingStubs::openRouterAnswer);
        server.requests.clear();
        service().embedDocuments(texts(4));
        assertThat(EmbeddingStubs.texts(server.requests.getFirst())).as("the others were cached").containsExactly("text c", "text d");
    }

    @Test
    void aRefusedTextAfterARestartDoesNotPauseQueries() {
        server.handle(r -> EmbeddingStubs.texts(r).contains("text b")
                ? EmbeddingStubs.json(400, "{}") : EmbeddingStubs.openRouterAnswer(r));
        service().embedDocuments(texts(2));
        EmbeddingService restarted = service();
        restarted.embedDocuments(texts(2));
        assertThat(restarted.embedQuery("q")).isPresent();
    }

    @Test
    void aWrongSettingEndsTheRunAlsoWithACache() {
        service().embedDocuments(texts(1));
        server.requests.clear();
        server.handle(EmbeddingStubs.failing(400, "{}"));
        service().embedDocuments(texts(9));
        assertThat(server.requests).hasSize(3);
    }

    @Test
    void unusableVectorsOnlyEndTheRun() {
        List<String> asked = new ArrayList<>();
        IndexTestSupport.embeddings(properties, other(asked, new float[] {0, 0}), "m").embedDocuments(texts(9));
        assertThat(asked).hasSize(3);
    }

    @Test
    void refusalsBeforeAnythingWorkedEndTheRun() {
        server.handle(EmbeddingStubs.failing(400, "{}"));    // e.g. a mistyped model or data-collection value
        service().embedDocuments(texts(9));
        assertThat(server.requests).hasSize(3);
    }

    @Test
    void aRefusedTextCostsOnlyItsOwnVector() {
        properties.getEmbeddings().setBatchSize(3);
        server.handle(r -> EmbeddingStubs.texts(r).contains("text e")
                ? EmbeddingStubs.json(400, "{}") : EmbeddingStubs.openRouterAnswer(r));
        assertThat(embedded(service().embedDocuments(texts(7)).orElseThrow()))
                .containsExactly(true, true, true, true, false, true, true);
    }

    /** Ollama answers 404 for a model that is not pulled, which Spring AI reports as not worth a retry. */
    @Test
    void anotherProvidersErrorsCountAsFailures() {
        AtomicInteger calls = new AtomicInteger();
        EmbeddingModel notPulled = new EmbeddingModel() {
            @Override
            public EmbeddingResponse call(EmbeddingRequest request) {
                calls.incrementAndGet();
                throw new org.springframework.ai.retry.NonTransientAiException("404 - model not found");
            }

            @Override
            public float[] embed(Document document) {
                throw new UnsupportedOperationException();
            }
        };
        EmbeddingService service = IndexTestSupport.embeddings(properties, notPulled, "m");
        service.embedDocuments(texts(9));
        assertThat(calls).hasValue(3);
        assertThat(service.embedQuery("q")).isEmpty();
        assertThat(calls).as("queries pause").hasValue(3);
    }

    @Test
    void aRefusedOrBlankQueryDoesNotPauseSemanticSearch() {
        server.handle(r -> EmbeddingStubs.texts(r).getFirst().equals("bad")
                ? EmbeddingStubs.json(400, "{}") : EmbeddingStubs.openRouterAnswer(r));
        EmbeddingService service = service();
        assertThat(service.embedQuery(" ")).isEmpty();
        assertThat(server.requests).isEmpty();
        assertThat(service.embedQuery("bad")).isEmpty();
        assertThat(service.embedQuery("good")).isPresent();
    }

    @Test
    void anUnusableVectorIsNeitherIndexedNorCached() {
        List<float[]> answers = List.of(new float[] {1, 2}, new float[] {0, 0}, new float[] {1, 2, 3},
                new float[] {3, 4}, new float[] {1, Float.NaN});
        EmbeddingModel model = other(new ArrayList<>(), answers.toArray(float[][]::new));
        assertThat(embedded(IndexTestSupport.embeddings(properties, model, "m").embedDocuments(texts(5)).orElseThrow()))
                .containsExactly(true, false, false, true, false);
        List<String> askedAgain = new ArrayList<>();
        IndexTestSupport.embeddings(properties, other(askedAgain, new float[] {5, 6}), "m").embedDocuments(texts(5));
        assertThat(askedAgain).containsExactly("text b", "text c", "text e");
    }

    @Test
    void anUnusableVectorLeavesTheOthersOfItsBatch() {
        properties.getEmbeddings().setBatchSize(3);
        server.handle(r -> EmbeddingStubs.json(200, "{\"data\":[{\"index\":0,\"embedding\":[1,2]},"
                + "{\"index\":1,\"embedding\":[0,0]},{\"index\":2,\"embedding\":[3,4]}]}"));
        assertThat(embedded(service().embedDocuments(texts(3)).orElseThrow())).containsExactly(true, false, true);
    }

    @Test
    void aModelWithTooManyDimensionsLeavesKeywordSearch() {
        List<String> asked = new ArrayList<>();
        float[] tooLong = new float[1025];
        java.util.Arrays.fill(tooLong, 1);

        KnowledgeIndexService index = IndexTestSupport.buildIndex(SAMPLE, properties,
                IndexTestSupport.embeddings(properties, other(asked, tooLong), "big"));

        assertThat(asked).as("it stops at the first answer").hasSize(1);
        assertThat(index.search("late fees", 5, null, null).hits()).isNotEmpty();
    }

    /** A model that is not OpenRouter's: it answers with the given vectors, the last one again and again. */
    private static EmbeddingModel other(List<String> asked, float[]... vectors) {
        AtomicInteger next = new AtomicInteger();
        return new EmbeddingModel() {
            @Override
            public EmbeddingResponse call(EmbeddingRequest request) {
                asked.addAll(request.getInstructions());
                return new EmbeddingResponse(List.of(
                        new Embedding(vectors[Math.min(next.getAndIncrement(), vectors.length - 1)], 0)));
            }

            @Override
            public float[] embed(Document document) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
