package io.kbserver.chat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;

import reactor.core.publisher.Flux;

/**
 * A chat model for tests: each {@link #stream} call plays the next scripted step and records the
 * prompt it got. A step is text chunks and/or tool calls; past the script, the last step repeats.
 * Like a real provider model it has its own options type and refuses prompts with another one.
 */
final class ScriptedChatModel implements ChatModel {

    private final Deque<Function<Prompt, Flux<ChatResponse>>> steps = new ArrayDeque<>();
    private Function<Prompt, Flux<ChatResponse>> last = p -> Flux.empty();
    final List<Prompt> prompts = new ArrayList<>();

    /** A step answering with these text chunks. */
    ScriptedChatModel text(String... chunks) {
        steps.add(p -> Flux.fromArray(chunks).map(ScriptedChatModel::chunk));
        return this;
    }

    /** A step calling one tool with JSON arguments, after an optional text chunk. */
    ScriptedChatModel tool(String name, String argumentsJson) {
        int n = steps.size() + 1;
        steps.add(p -> Flux.just(chunk("Let me look that up. "),
                response(AssistantMessage.builder().content("")
                        .toolCalls(List.of(new ToolCall("call-" + n, "function", name, argumentsJson))).build())));
        return this;
    }

    /** A step that fails. */
    ScriptedChatModel fail(Throwable error) {
        steps.add(p -> Flux.error(error));
        return this;
    }

    @Override
    public ChatOptions getOptions() {
        return OllamaChatOptions.builder().model("scripted-default").build();
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        // as OllamaChatModel does: the prompt's options must be the provider's own type
        OllamaChatOptions.class.cast(prompt.getOptions());
        prompts.add(prompt);
        if (!steps.isEmpty()) {
            last = steps.poll();
        }
        return last.apply(prompt);
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        throw new UnsupportedOperationException("the chat streams");
    }

    static ChatResponse chunk(String text) {
        return response(new AssistantMessage(text));
    }

    private static ChatResponse response(AssistantMessage message) {
        return new ChatResponse(List.of(new Generation(message)));
    }
}
