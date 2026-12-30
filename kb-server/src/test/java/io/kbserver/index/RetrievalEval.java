package io.kbserver.index;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.kbserver.KbServerApplication;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.ConceptRelations.Lookup;
import io.kbserver.index.KnowledgeIndexService.IndexStats;
import io.kbserver.index.KnowledgeIndexService.SearchHit;
import io.kbserver.index.KnowledgeIndexService.SearchMode;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.yaml.snakeyaml.Yaml;

/**
 * Measures search quality: document-level recall@5 and MRR of a golden file's query sets, per search
 * mode. It never reports a figure for a search that ran without the vectors it needs.
 */
final class RetrievalEval {

    static final String GOLDEN = "golden";
    static final String EVERYDAY = "everyday";

    /** Sections asked for per query; distinct documents are ranked by their best section. */
    private static final int TOP_K = 20;
    private static final int CUTOFF = 5;

    private RetrievalEval() {
    }

    /** {@code relatedTo} (path, id or name) limits the search as in the MCP tool; null for all documents. */
    record GoldenQuery(String query, List<String> expected, String relatedTo, int relatedDepth) {
    }

    /** {@code everyday}: queries in other words than the pages use; no floors apply to them. */
    record GoldenSet(List<GoldenQuery> queries, List<GoldenQuery> everyday, Map<String, Object> baseline,
                     Set<String> excludeFolders) {

        @SuppressWarnings("unchecked")
        static GoldenSet load(InputStream in) {
            Map<String, Object> root = new Yaml().load(in);
            return new GoldenSet(queries(root, "queries"), queries(root, EVERYDAY),
                    (Map<String, Object>) root.getOrDefault("baseline", Map.of()),
                    Set.copyOf((List<String>) root.getOrDefault("excludeFolders", List.of())));
        }

        @SuppressWarnings("unchecked")
        private static List<GoldenQuery> queries(Map<String, Object> root, String key) {
            return ((List<Map<String, Object>>) root.getOrDefault(key, List.of())).stream()
                    .map(q -> new GoldenQuery((String) q.get("query"), (List<String>) q.get("expected"),
                            (String) q.get("relatedTo"), ((Number) q.getOrDefault("relatedDepth", 1)).intValue()))
                    .toList();
        }

        double floor(String metric, double defaultFloor) {
            return ((Number) baseline.getOrDefault(metric, defaultFloor)).doubleValue();
        }
    }

    /** {@code rank} of the first expected document among the first five, 0 when none is there. */
    record Result(GoldenQuery query, int rank, List<String> documents) {
    }

    record Figure(String set, SearchMode mode, List<Result> results) {

        double recallAt5() {
            return results.stream().filter(r -> r.rank() > 0).count() / (double) results.size();
        }

        double mrr() {
            return results.stream().mapToDouble(r -> r.rank() == 0 ? 0 : 1.0 / r.rank()).sum() / results.size();
        }
    }

    record Report(List<Figure> figures, IndexStats stats) {

        Figure figure(String set, SearchMode mode) {
            return figures.stream().filter(f -> f.set().equals(set) && f.mode() == mode).findFirst().orElseThrow();
        }

        /** Floors hold for keyword search on the golden set: it is measured in every run. */
        void requireFloors(double recall, double mrr) {
            Figure keyword = figure(GOLDEN, SearchMode.KEYWORD);
            if (keyword.recallAt5() < recall) {
                throw new AssertionError("recall@5 regression: %.3f < baseline %.2f%n%s".formatted(keyword.recallAt5(), recall, text()));
            }
            if (keyword.mrr() < mrr) {
                throw new AssertionError("MRR regression: %.3f < baseline %.2f%n%s".formatted(keyword.mrr(), mrr, text()));
            }
        }

        String text() {
            StringBuilder out = new StringBuilder("documents: %d   sections: %d   embedding model: %s%n".formatted(
                    stats.documentCount(), stats.chunkCount(), stats.vectorSearchEnabled() ? stats.embeddingModel() : "none"));
            if (!stats.vectorSearchEnabled()) {
                out.append("semantic and hybrid search not measured: no embedding provider chosen\n");
            }
            for (Figure f : figures) {
                out.append("%-9s %-9s queries: %3d   recall@5: %.3f   MRR: %.3f%n".formatted(
                        f.set(), name(f.mode()), f.results().size(), f.recallAt5(), f.mrr()));
            }
            for (Figure f : figures) {
                for (Result r : f.results()) {
                    out.append(r.rank() == 0
                            ? "MISS  %s %s \"%s\" got: %s%n".formatted(f.set(), name(f.mode()), r.query().query(), r.documents())
                            : "RANK %d %s %s \"%s\"%n".formatted(r.rank(), f.set(), name(f.mode()), r.query().query()));
                }
            }
            return out.toString();
        }

        private static String name(SearchMode mode) {
            return mode.name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The application without a web server, serving one repository with embeddings from {@code provider}:
     * the eval then measures the server's own wiring and defaults. An API key comes from the environment.
     *
     * @param repository    {@code name=dir}
     * @param searchExclude folders of the repository that search leaves out, comma-separated
     * @param model         an embedding model, or empty for the provider's default
     * @param cache         where vectors are kept between runs
     */
    static ConfigurableApplicationContext application(String repository, String searchExclude, String provider,
                                                      String model, Path cache, String... more) {
        int eq = repository.indexOf('=');
        List<String> arguments = new ArrayList<>(List.of(
                "--spring.main.web-application-type=none",
                "--spring.ai.mcp.server.stdio=false",
                "--knowledge.chat.enabled=false",
                "--knowledge.repositories[0].name=" + repository.substring(0, eq),
                "--knowledge.repositories[0].path=" + repository.substring(eq + 1),
                "--knowledge.repositories[0].search-exclude=" + searchExclude,
                "--knowledge.index.cache-dir=" + cache,
                "--knowledge.index.embeddings.enabled=true",
                "--knowledge.index.embeddings.provider=" + provider,
                // Spring AI's own setting wins over it: text must not go to a provider set in the environment
                "--" + EmbeddingProviderEnvironment.SELECTOR + "=" + provider,
                "--knowledge.index.embeddings.model=" + model));
        arguments.addAll(List.of(more));
        return SpringApplication.run(KbServerApplication.class, arguments.toArray(String[]::new));
    }

    /** Measures an {@link #application}; it fails when the provider gave no vectors. */
    static Report run(ApplicationContext application, GoldenSet golden) {
        KnowledgeIndexService index = application.getBean(KnowledgeIndexService.class);
        if (!index.getStats().vectorSearchEnabled()) {
            throw new IllegalStateException("Nothing measured: no section has a vector; logs/kb-server.log says why");
        }
        return run(index, application.getBean(ConceptRelations.class), golden);
    }

    static Report run(KnowledgeIndexService index, ConceptRelations relations, GoldenSet golden) {
        IndexStats stats = index.getStats();
        if (stats.vectorSearchEnabled() && stats.embeddedChunks() < stats.chunkCount()) {
            throw new IllegalStateException("Nothing measured: only %d of %d sections have a vector"
                    .formatted(stats.embeddedChunks(), stats.chunkCount()));
        }
        List<SearchMode> modes = stats.vectorSearchEnabled()
                ? List.of(SearchMode.KEYWORD, SearchMode.SEMANTIC, SearchMode.HYBRID) : List.of(SearchMode.KEYWORD);
        List<Figure> figures = new ArrayList<>();
        for (Map.Entry<String, List<GoldenQuery>> set : List.of(
                Map.entry(GOLDEN, golden.queries()), Map.entry(EVERYDAY, golden.everyday()))) {
            if (set.getValue().isEmpty()) {
                continue;
            }
            for (SearchMode mode : modes) {
                figures.add(new Figure(set.getKey(), mode,
                        set.getValue().stream().map(q -> measure(index, relations, q, mode)).toList()));
            }
        }
        return new Report(figures, stats);
    }

    private static Result measure(KnowledgeIndexService index, ConceptRelations relations, GoldenQuery q, SearchMode mode) {
        Set<String> scope = scope(relations, q);
        List<SearchHit> hits = index.search(q.query(), TOP_K, null, null, null, null, null, scope, mode).hits();
        // No vector rank: the query has no vector, unless its scope has nothing to find
        if (mode != SearchMode.KEYWORD && hits.stream().allMatch(h -> h.vectorRank() == null)
                && (scope == null
                    || !index.search(q.query(), 1, null, null, null, null, null, scope, SearchMode.SEMANTIC).hits().isEmpty()
                    || index.search(q.query(), 1, null, null, SearchMode.SEMANTIC).hits().isEmpty())) {
            throw new IllegalStateException("Nothing measured: query not embedded: \"" + q.query() + "\"");
        }
        Set<String> ranked = new LinkedHashSet<>();
        hits.forEach(h -> ranked.add(h.path()));
        List<String> top = ranked.stream().limit(CUTOFF).toList();
        int rank = 0;
        for (int i = 0; i < top.size() && rank == 0; i++) {
            rank = q.expected().contains(top.get(i)) ? i + 1 : 0;
        }
        return new Result(q, rank, top);
    }

    private static Set<String> scope(ConceptRelations relations, GoldenQuery q) {
        if (q.relatedTo() == null) {
            return null;
        }
        Lookup lookup = relations.lookup(q.relatedTo());
        if (lookup.entity() == null) {
            throw new IllegalStateException("relatedTo '%s' of query \"%s\" names %s".formatted(q.relatedTo(), q.query(),
                    lookup.candidates().isEmpty() ? "no document" : "several documents"));
        }
        return relations.scope(lookup.entity().path(), q.relatedDepth());
    }
}
