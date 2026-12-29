package io.kbserver.index;

import java.util.Locale;
import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Chooses the one embedding model that is created, from {@code knowledge.index.embeddings.provider}:
 * it sets {@code spring.ai.model.embedding} (unless the deployment set it), which Spring AI's Ollama
 * auto-configuration and {@link OpenRouterEmbeddingConfig} key on.
 *
 * <p>{@code openrouter} without an API key, and an unknown provider, select {@code none}: no model
 * is built and search is keyword only; {@link EmbeddingService} logs why.
 */
public class EmbeddingProviderEnvironment implements EnvironmentPostProcessor, Ordered {

    static final String SELECTOR = "spring.ai.model.embedding";
    static final String OLLAMA_MODEL = "spring.ai.ollama.embedding.options.model";
    private static final String PREFIX = "knowledge.index.embeddings.";

    public static final String OLLAMA = "ollama";
    public static final String OPENROUTER = "openrouter";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String provider = provider(environment.getProperty(PREFIX + "provider"));
        String model = environment.getProperty(PREFIX + "model");
        if (provider.equals(OLLAMA) && model != null && !model.isBlank()) {
            // first: application.yml names Ollama's default model
            environment.getPropertySources().addFirst(
                    new MapPropertySource("knowledgeEmbeddingModel", Map.of(OLLAMA_MODEL, model.strip())));
        }
        String key = environment.getProperty(PREFIX + "openrouter.api-key");
        if (OPENROUTER.equalsIgnoreCase(environment.getProperty(SELECTOR)) && (key == null || key.isBlank())) {
            // selected by the deployment itself: without a key no page text may be sent. The provider is
            // set as well, so that the warning names the missing key
            environment.getPropertySources().addFirst(
                    new MapPropertySource("knowledgeEmbeddingProvider",
                            Map.of(SELECTOR, "none", PREFIX + "provider", OPENROUTER)));
        } else if (!environment.containsProperty(SELECTOR)) {
            String selector = selector(provider, key);
            environment.getPropertySources().addLast(
                    new MapPropertySource("knowledgeEmbeddingProvider", Map.of(SELECTOR, selector)));
        }
    }

    /** The provider name as configured, normalised; blank means the default, {@code ollama}. */
    static String provider(String configured) {
        String p = configured == null ? "" : configured.strip().toLowerCase(Locale.ROOT);
        return p.isEmpty() ? OLLAMA : p;
    }

    private static String selector(String provider, String openRouterKey) {
        return switch (provider) {
            case OLLAMA -> OLLAMA;
            case OPENROUTER -> openRouterKey == null || openRouterKey.isBlank() ? "none" : OPENROUTER;
            default -> "none";
        };
    }

    @Override
    public int getOrder() {
        // after the application*.yml files and the environment are read
        return Ordered.LOWEST_PRECEDENCE;
    }
}
