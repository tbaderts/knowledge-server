package io.kbserver.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * The knowledge-base chat ({@code knowledge.chat.*}). Off by default: a deployment enables it and
 * names a chat model that supports tool calling. Non-positive limits fall back to the defaults.
 *
 * @param enabled            whether {@code /api/kb/chat} answers at all
 * @param model              the chat model; empty means the provider's own default
 *                           ({@code spring.ai.ollama.chat.options.model})
 * @param maxSteps           tool calls per question before the answer stops as incomplete
 * @param maxHistoryMessages messages sent to the model: earlier exchanges plus the new question
 * @param maxMessageChars    characters of one conversation message the model receives
 * @param maxToolResultChars characters of one tool result the model receives
 * @param provider           {@code ollama} (default) or {@code anthropic}; see {@link ChatProviderEnvironment}
 */
@ConfigurationProperties("knowledge.chat")
public record ChatProperties(boolean enabled, String model, int maxSteps, int maxHistoryMessages,
                             int maxMessageChars, int maxToolResultChars, String provider) {

    public static final int DEFAULT_MAX_STEPS = 8;
    public static final int DEFAULT_MAX_HISTORY_MESSAGES = 21;
    public static final int DEFAULT_MAX_MESSAGE_CHARS = 8_000;
    public static final int DEFAULT_MAX_TOOL_RESULT_CHARS = 20_000;

    @ConstructorBinding
    public ChatProperties {
        model = model == null ? "" : model.strip();
        maxSteps = maxSteps > 0 ? maxSteps : DEFAULT_MAX_STEPS;
        maxHistoryMessages = maxHistoryMessages > 0 ? maxHistoryMessages : DEFAULT_MAX_HISTORY_MESSAGES;
        maxMessageChars = maxMessageChars > 0 ? maxMessageChars : DEFAULT_MAX_MESSAGE_CHARS;
        maxToolResultChars = maxToolResultChars > 0 ? maxToolResultChars : DEFAULT_MAX_TOOL_RESULT_CHARS;
        provider = ChatProviderEnvironment.provider(provider);
    }

    /** The default provider, Ollama. */
    public ChatProperties(boolean enabled, String model, int maxSteps, int maxHistoryMessages,
                          int maxMessageChars, int maxToolResultChars) {
        this(enabled, model, maxSteps, maxHistoryMessages, maxMessageChars, maxToolResultChars, null);
    }

    /** Enabled or not, with every other value at its default. */
    public static ChatProperties defaults(boolean enabled) {
        return new ChatProperties(enabled, "", 0, 0, 0, 0, null);
    }
}
