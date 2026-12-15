package io.kbserver.chat;

import java.util.Locale;
import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Chooses the one chat model Spring AI creates, from {@code knowledge.chat.provider}: it sets
 * {@code spring.ai.model.chat} (unless the deployment set it), which the Ollama and Anthropic
 * auto-configurations both key on. Without it both would create a chat model.
 *
 * <p>{@code anthropic} without an API key, and an unknown provider, select {@code none}: no chat
 * model is built, so a missing key can never fail startup; the chat status says why instead.
 * Embeddings ({@code spring.ai.model.embedding}) are not affected.
 */
public class ChatProviderEnvironment implements EnvironmentPostProcessor, Ordered {

    static final String SELECTOR = "spring.ai.model.chat";
    static final String PROVIDER = "knowledge.chat.provider";
    static final String ANTHROPIC_KEY = "spring.ai.anthropic.api-key";

    public static final String OLLAMA = "ollama";
    public static final String ANTHROPIC = "anthropic";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.containsProperty(SELECTOR)) {
            return;
        }
        String selector = selector(environment.getProperty(PROVIDER), environment.getProperty(ANTHROPIC_KEY));
        environment.getPropertySources().addLast(new MapPropertySource("knowledgeChatProvider", Map.of(SELECTOR, selector)));
    }

    /** The provider name as configured, normalised; blank means the default, {@code ollama}. */
    public static String provider(String configured) {
        String p = configured == null ? "" : configured.strip().toLowerCase(Locale.ROOT);
        return p.isEmpty() ? OLLAMA : p;
    }

    static String selector(String configuredProvider, String anthropicKey) {
        return switch (provider(configuredProvider)) {
            case OLLAMA -> OLLAMA;
            case ANTHROPIC -> anthropicKey == null || anthropicKey.isBlank() ? "none" : ANTHROPIC;
            default -> "none";
        };
    }

    @Override
    public int getOrder() {
        // after the application*.yml files and the environment are read
        return Ordered.LOWEST_PRECEDENCE;
    }
}
