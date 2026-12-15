package io.kbserver.chat;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.DocumentRepository.DocMeta;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Chat over the knowledge base: a question goes to the chat model with the knowledge base tools,
 * and the service runs the tool calls the model asks for, step by step, until the model answers
 * or the step limit is reached. The answer streams as {@link ChatEvent}s: text and tool events,
 * then exactly one {@link ChatEvent.Done} (with the sources) or {@link ChatEvent.Error}.
 *
 * <p>The tools are the knowledge base's own read-only tools, so every path the model passes is
 * confined to the repositories as for MCP clients; a tool problem goes back to the model as an
 * {@code Error:} result.
 */
@Slf4j
public class KnowledgeChatService {

    private static final String TRUNCATED = "… (truncated)";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ObjectProvider<ChatModel> chatModel;
    private final List<ToolCallback> tools;
    private final DocumentRepository documents;
    private final ChatProperties properties;
    /** Only to tell whether it is set and to keep it out of error messages; never logged or returned. */
    private final String anthropicKey;

    public KnowledgeChatService(ObjectProvider<ChatModel> chatModel, List<ToolCallback> tools,
                                DocumentRepository documents, ChatProperties properties, String anthropicKey) {
        this.chatModel = chatModel;
        this.tools = List.copyOf(tools);
        this.documents = documents;
        this.properties = properties;
        this.anthropicKey = anthropicKey == null ? "" : anthropicKey.strip();
    }

    /** Whether chat answers, and through which provider; it does not contact the model. */
    public ChatStatus status() {
        String provider = properties.provider();
        if (!properties.enabled()) {
            return new ChatStatus(false, provider, null, "Chat is not enabled: set knowledge.chat.enabled=true and a chat model.");
        }
        if (!ChatProviderEnvironment.OLLAMA.equals(provider) && !ChatProviderEnvironment.ANTHROPIC.equals(provider)) {
            return new ChatStatus(false, provider, null, "Unknown chat provider '" + provider + "': use ollama or anthropic.");
        }
        if (ChatProviderEnvironment.ANTHROPIC.equals(provider) && anthropicKey.isEmpty()) {
            return new ChatStatus(false, provider, null, "No Anthropic API key: set ANTHROPIC_API_KEY.");
        }
        ChatModel model = chatModel.getIfAvailable();
        if (model == null) {
            return new ChatStatus(false, provider, null, "No chat model is configured.");
        }
        return new ChatStatus(true, provider, modelName(model), null);
    }

    /** Answers the last question of a (validated) conversation. */
    public Flux<ChatEvent> chat(List<ChatMessage> conversation) {
        ChatModel model = chatModel.getIfAvailable();
        if (model == null) {
            return Flux.just(new ChatEvent.Error("No chat model is configured."));
        }
        Set<String> known = documents.listAll().stream().map(DocMeta::path).collect(Collectors.toSet());
        ChatSources sources = new ChatSources(known);
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(ChatPrompts.system()));
        List<ChatMessage> recent = conversation.subList(
                Math.max(0, conversation.size() - properties.maxHistoryMessages()), conversation.size());
        for (ChatMessage m : recent) {
            String content = truncate(m.content(), properties.maxMessageChars());
            messages.add(ChatMessage.ASSISTANT.equals(m.role()) ? new AssistantMessage(content) : new UserMessage(content));
        }
        return step(model, messages, 0, sources)
                .onErrorResume(e -> {
                    String message = redact(readable(e));
                    log.warn("[Chat] the answer failed: {}", message);
                    return Flux.just(new ChatEvent.Error(message));
                });
    }

    /** One model call; then the tool calls it asked for and the next step, or the end. */
    private Flux<ChatEvent> step(ChatModel model, List<Message> messages, int stepsUsed, ChatSources sources) {
        StringBuilder text = new StringBuilder();
        List<ToolCall> calls = new ArrayList<>();
        Flux<ChatEvent> streamed = model.stream(new Prompt(List.copyOf(messages), options(model)))
                .flatMapIterable(response -> {
                    List<ChatEvent> out = new ArrayList<>();
                    for (Generation g : results(response)) {
                        AssistantMessage message = g.getOutput();
                        if (message == null) {
                            continue;
                        }
                        if (message.getText() != null && !message.getText().isEmpty()) {
                            text.append(message.getText());
                            out.add(new ChatEvent.Text(message.getText()));
                        }
                        if (message.hasToolCalls()) {
                            calls.addAll(message.getToolCalls());
                        }
                    }
                    return out;
                });
        return streamed.concatWith(Flux.defer(() -> {
            if (calls.isEmpty()) {
                return Flux.just(new ChatEvent.Done(sources.list(), false));
            }
            if (stepsUsed + calls.size() > properties.maxSteps()) {
                log.info("[Chat] step limit {} reached", properties.maxSteps());
                return Flux.just(new ChatEvent.Done(sources.list(), true));
            }
            // the tool events go out first, so a client shows what is running while it runs
            Flux<ChatEvent> toolEvents = Flux.fromIterable(calls).map(c -> new ChatEvent.Tool(c.name()));
            return toolEvents.concatWith(Mono.fromCallable(() -> runTools(calls, sources))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMapMany(responses -> {
                        List<Message> next = new ArrayList<>(messages);
                        next.add(AssistantMessage.builder().content(text.toString()).toolCalls(List.copyOf(calls)).build());
                        next.add(ToolResponseMessage.builder().responses(responses).build());
                        return step(model, next, stepsUsed + calls.size(), sources);
                    }));
        }));
    }

    private List<ToolResponse> runTools(List<ToolCall> calls, ChatSources sources) {
        List<ToolResponse> responses = new ArrayList<>();
        for (ToolCall call : calls) {
            String result = runTool(call);
            sources.record(call.name(), arguments(call.arguments()), result);
            String id = call.id() == null || call.id().isBlank() ? call.name() : call.id();
            responses.add(new ToolResponse(id, call.name(), truncate(result, properties.maxToolResultChars())));
        }
        return responses;
    }

    private String runTool(ToolCall call) {
        ToolCallback tool = tools.stream().filter(t -> t.getToolDefinition().name().equals(call.name())).findFirst().orElse(null);
        if (tool == null) {
            log.info("[Chat] the model called an unknown tool '{}'", call.name());
            return "Error: unknown tool " + call.name() + ".";
        }
        String arguments = call.arguments() == null || call.arguments().isBlank() ? "{}" : call.arguments();
        log.info("[Chat] tool {} {}", call.name(), arguments);
        try {
            String result = tool.call(arguments);
            return result == null ? "" : result;
        } catch (RuntimeException e) {
            log.info("[Chat] tool {} failed: {}", call.name(), e.getMessage());
            return "Error: " + e.getMessage();
        }
    }

    /**
     * The options of one model call: the model's own default options (a provider such as Ollama
     * accepts only its own options type) with the tools and, when configured, the model name.
     */
    private ChatOptions options(ChatModel model) {
        ToolCallingChatOptions.Builder<?> builder = defaultOptions(model) instanceof ToolCallingChatOptions own
                ? own.mutate()
                : ToolCallingChatOptions.builder();
        builder.toolCallbacks(tools);
        if (!properties.model().isEmpty()) {
            builder.model(properties.model());
        }
        return builder.build();
    }

    private static ChatOptions defaultOptions(ChatModel model) {
        try {
            return model.getOptions();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String modelName(ChatModel model) {
        if (!properties.model().isEmpty()) {
            return properties.model();
        }
        ChatOptions defaults = defaultOptions(model);
        return defaults == null ? null : defaults.getModel();
    }

    private static List<Generation> results(ChatResponse response) {
        return response == null || response.getResults() == null ? List.of() : response.getResults();
    }

    private static Map<String, Object> arguments(String json) {
        try {
            return json == null || json.isBlank() ? Map.of() : JSON.readValue(json, new TypeReference<>() { });
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String truncate(String s, int max) {
        String text = s == null ? "" : s;
        return text.length() <= max ? text : text.substring(0, max) + TRUNCATED;
    }

    /** The text with the configured API key, should a provider echo it, replaced by {@code [redacted]}. */
    String redact(String text) {
        return anthropicKey.isEmpty() || text == null ? text : text.replace(anthropicKey, "[redacted]");
    }

    /** A message a user can act on: the model server is down, or what failed. */
    static String readable(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException) {
                return "The chat model is unreachable: " + t.getMessage();
            }
        }
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return "The chat model failed: " + message;
    }
}
