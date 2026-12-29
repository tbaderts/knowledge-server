package io.kbserver.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

/** Which embedding model is created: one at most, and none when it could not work. */
class EmbeddingProviderEnvironmentTest {

    private static final String SELECTOR = "spring.ai.model.embedding";
    private static final String OLLAMA_MODEL = "spring.ai.ollama.embedding.options.model";

    private static MockEnvironment processed(MockEnvironment env) {
        new EmbeddingProviderEnvironment().postProcessEnvironment(env, new SpringApplication());
        return env;
    }

    @ParameterizedTest(name = "provider={0} key={1} -> {2}")
    @CsvSource(nullValues = "null", value = {
            "null,          null,   ollama",
            "'',            null,   ollama",
            "' Ollama',     null,   ollama",
            "openrouter,    or-key, openrouter",
            "' OpenRouter', or-key, openrouter",
            "openrouter,    null,   none",
            "openrouter,    '  ',   none",
            "openai,        or-key, none",
    })
    void selectsTheEmbeddingModel(String provider, String key, String expected) {
        MockEnvironment env = new MockEnvironment();
        if (provider != null) env.setProperty("knowledge.index.embeddings.provider", provider);
        if (key != null) env.setProperty("knowledge.index.embeddings.openrouter.api-key", key);
        assertThat(processed(env).getProperty(SELECTOR)).isEqualTo(expected);
    }

    @Test
    void anExplicitSelectionIsKept() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("knowledge.index.embeddings.provider", "openrouter")
                .withProperty(SELECTOR, "ollama");
        assertThat(processed(env).getProperty(SELECTOR)).isEqualTo("ollama");
    }

    @Test
    void anExplicitSelectionOfOpenRouterStillNeedsAKey() {
        MockEnvironment withoutKey = processed(new MockEnvironment().withProperty(SELECTOR, "OpenRouter"));
        assertThat(withoutKey.getProperty(SELECTOR)).isEqualTo("none");
        assertThat(withoutKey.getProperty("knowledge.index.embeddings.provider"))
                .as("the warning names the missing key").isEqualTo("openrouter");
        assertThat(processed(new MockEnvironment().withProperty(SELECTOR, "openrouter")
                .withProperty("knowledge.index.embeddings.openrouter.api-key", "or-key")).getProperty(SELECTOR))
                .isEqualTo("openrouter");
    }

    @Test
    void theModelSettingReachesOllamaOnlyForOllama() {
        MockEnvironment ollama = new MockEnvironment()
                .withProperty(OLLAMA_MODEL, "mxbai-embed-large")
                .withProperty("knowledge.index.embeddings.model", "bge-m3");
        assertThat(processed(ollama).getProperty(OLLAMA_MODEL)).isEqualTo("bge-m3");

        MockEnvironment unset = new MockEnvironment()
                .withProperty(OLLAMA_MODEL, "mxbai-embed-large")
                .withProperty("knowledge.index.embeddings.model", "");
        assertThat(processed(unset).getProperty(OLLAMA_MODEL)).isEqualTo("mxbai-embed-large");

        MockEnvironment openRouter = new MockEnvironment()
                .withProperty(OLLAMA_MODEL, "mxbai-embed-large")
                .withProperty("knowledge.index.embeddings.provider", "openrouter")
                .withProperty("knowledge.index.embeddings.model", "baai/bge-m3");
        assertThat(processed(openRouter).getProperty(OLLAMA_MODEL)).isEqualTo("mxbai-embed-large");
    }
}
