package io.kbserver.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

/** Which chat model Spring AI creates: one at most, and none when it could not work. */
class ChatProviderEnvironmentTest {

    private static String selected(MockEnvironment env) {
        new ChatProviderEnvironment().postProcessEnvironment(env, new SpringApplication());
        return env.getProperty("spring.ai.model.chat");
    }

    @ParameterizedTest(name = "provider={0} key={1} -> {2}")
    @CsvSource(nullValues = "null", value = {
            "null,      null,    ollama",
            "ollama,    null,    ollama",
            "' Ollama', null,    ollama",
            "anthropic, sk-test, anthropic",
            "ANTHROPIC, sk-test, anthropic",
            "anthropic, null,    none",
            "anthropic, '  ',    none",
            "openai,    sk-test, none",
            "'',        null,    ollama",
    })
    void selectsTheChatModel(String provider, String key, String expected) {
        MockEnvironment env = new MockEnvironment();
        if (provider != null) env.setProperty("knowledge.chat.provider", provider);
        if (key != null) env.setProperty("spring.ai.anthropic.api-key", key);
        assertEquals(expected, selected(env));
    }

    @Test
    void anExplicitSelectionIsKept() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("knowledge.chat.provider", "anthropic")
                .withProperty("spring.ai.model.chat", "ollama");
        assertEquals("ollama", selected(env));
    }
}
