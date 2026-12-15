package io.kbserver.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ConnectException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import io.kbserver.chat.ChatEvent.Done;
import io.kbserver.chat.ChatEvent.Error;
import io.kbserver.chat.ChatEvent.Text;
import io.kbserver.chat.ChatEvent.Tool;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;

/** The chat's tool loop over the real knowledge base tools, with a scripted model. */
class KnowledgeChatServiceTest {

    @TempDir
    static Path root;

    static ChatTestSupport kb;

    @BeforeAll
    static void setUp() throws IOException {
        kb = ChatTestSupport.sampleRepository(root);
        // a file beside the repository that the chat must never read
        Files.writeString(root.resolve("secret.md"), "# Secret\n\nTOP-SECRET-TOKEN\n");
    }

    private static List<ChatEvent> run(ChatModel model, ChatProperties properties, List<ChatMessage> conversation) {
        return kb.service(model, properties).chat(conversation).collectList().block();
    }

    private static List<ChatEvent> ask(ChatModel model, String question) {
        return run(model, ChatProperties.defaults(true), List.of(new ChatMessage("user", question)));
    }

    @Test
    void searchThenReadStreamsTextAndListsSources() {
        String doc = kb.repo() + "/lifecycle.md";
        ScriptedChatModel model = new ScriptedChatModel()
                .tool("searchKnowledgeBase", "{\"query\":\"renewal request\"}")
                .tool("readKnowledgeBase", "{\"path\":\"" + doc + "\"}")
                .text("A renewal moves the loan ", "to **PendingRenewal**. (", doc + ")");

        List<ChatEvent> events = ask(model, "How do renewals work?");

        List<String> text = events.stream().filter(Text.class::isInstance).map(e -> ((Text) e).text()).toList();
        assertTrue(String.join("", text).contains("to **PendingRenewal**"), "the answer text is streamed: " + text);
        assertEquals(List.of("searchKnowledgeBase", "readKnowledgeBase"),
                events.stream().filter(Tool.class::isInstance).map(e -> ((Tool) e).name()).toList());
        assertEquals(new Done(List.of(doc), false), events.getLast(), "exactly one final event, last");
        assertEquals(1, events.stream().filter(e -> e instanceof Done || e instanceof Error).count());

        // the model got the system prompt and the tool results
        Message system = model.prompts.get(0).getInstructions().get(0);
        assertInstanceOf(SystemMessage.class, system);
        assertTrue(system.getText().contains("search the knowledge base"), system.getText());
        ToolResponseMessage read = lastToolResponse(model.prompts.get(2).getInstructions());
        assertTrue(read.getResponses().get(0).responseData().contains("PendingRenewal"), "the read result went back to the model");
    }

    @Test
    void usesTheModelsOwnOptionsWithTheToolsAndTheConfiguredModel() {
        ScriptedChatModel model = new ScriptedChatModel().text("ok");
        List<ChatEvent> events = run(model, new ChatProperties(true, "my-model", 0, 0, 0, 0), List.of(new ChatMessage("user", "q")));
        assertEquals(new Done(List.of(), false), events.getLast(), "no error: " + events);
        var options = assertInstanceOf(org.springframework.ai.ollama.api.OllamaChatOptions.class, model.prompts.get(0).getOptions());
        assertEquals("my-model", options.getModel());
        assertEquals(List.of("getKnowledgeBaseOverview", "getRelatedKnowledge", "readKnowledgeBase", "searchKnowledgeBase"),
                options.getToolCallbacks().stream().map(t -> t.getToolDefinition().name()).sorted().toList());

        ScriptedChatModel defaults = new ScriptedChatModel().text("ok");
        run(defaults, ChatProperties.defaults(true), List.of(new ChatMessage("user", "q")));
        assertEquals("scripted-default", defaults.prompts.get(0).getOptions().getModel(), "without a configured model, the model's own default");
    }

    @Test
    void sendsSystemPlusLast21Messages() {
        List<ChatMessage> conversation = new ArrayList<>();
        IntStream.range(0, 15).forEach(i -> {
            conversation.add(new ChatMessage("user", "question " + i));
            conversation.add(new ChatMessage("assistant", "answer " + i));
        });
        conversation.add(new ChatMessage("user", "the new question"));
        ScriptedChatModel model = new ScriptedChatModel().text("ok");

        run(model, ChatProperties.defaults(true), conversation);

        List<Message> sent = model.prompts.get(0).getInstructions();
        assertEquals(22, sent.size(), "the system prompt plus 21 messages");
        assertEquals(MessageType.SYSTEM, sent.get(0).getMessageType());
        assertEquals("question 5", sent.get(1).getText(), "10 earlier exchanges: from question 5 on");
        assertEquals(MessageType.ASSISTANT, sent.get(2).getMessageType());
        assertEquals("the new question", sent.getLast().getText());
        assertEquals(MessageType.USER, sent.getLast().getMessageType());
    }

    @Test
    void truncatesLongMessages() {
        ScriptedChatModel model = new ScriptedChatModel().text("ok");
        run(model, ChatProperties.defaults(true), List.of(new ChatMessage("user", "x".repeat(20_000))));
        String sent = model.prompts.get(0).getInstructions().getLast().getText();
        assertTrue(sent.length() < ChatProperties.DEFAULT_MAX_MESSAGE_CHARS + 50, "cut to the limit: " + sent.length());
        assertTrue(sent.startsWith("x".repeat(ChatProperties.DEFAULT_MAX_MESSAGE_CHARS)));
        assertTrue(sent.endsWith("… (truncated)"));
    }

    @Test
    void stopsAtStepLimitWithIncomplete() {
        ScriptedChatModel model = new ScriptedChatModel().tool("searchKnowledgeBase", "{\"query\":\"loans\"}");

        List<ChatEvent> events = ask(model, "Tell me everything");

        long tools = events.stream().filter(Tool.class::isInstance).count();
        assertEquals(ChatProperties.DEFAULT_MAX_STEPS, tools, "tool calls stop at the limit");
        assertInstanceOf(Done.class, events.getLast());
        assertTrue(((Done) events.getLast()).incomplete());
        assertEquals(List.of(kb.repo() + "/lifecycle.md", kb.repo() + "/fees.md"), ((Done) events.getLast()).sources(),
                "the search hits, each once although the search ran eight times");

        ChatProperties two = new ChatProperties(true, "", 2, 0, 0, 0);
        List<ChatEvent> limited = run(new ScriptedChatModel().tool("searchKnowledgeBase", "{\"query\":\"loans\"}"),
                two, List.of(new ChatMessage("user", "q")));
        assertEquals(2, limited.stream().filter(Tool.class::isInstance).count());
        assertTrue(((Done) limited.getLast()).incomplete());
    }

    @Test
    void truncatesToolResults() {
        ScriptedChatModel model = new ScriptedChatModel()
                .tool("readKnowledgeBase", "{\"path\":\"" + kb.repo() + "/lifecycle.md\"}").text("done");
        run(model, new ChatProperties(true, "", 0, 0, 0, 100), List.of(new ChatMessage("user", "q")));
        String result = lastToolResponse(model.prompts.get(1).getInstructions()).getResponses().get(0).responseData();
        assertTrue(result.length() < 130 && result.endsWith("… (truncated)"), result);
    }

    @Test
    void readOutsideRepositoryIsToolErrorAndNoSource() {
        String absolute = root.resolve("secret.md").toAbsolutePath().toString().replace('\\', '/');
        ScriptedChatModel model = new ScriptedChatModel()
                .tool("readKnowledgeBase", "{\"path\":\"../secret.md\"}")
                .tool("readKnowledgeBase", "{\"path\":\"" + absolute + "\"}")
                .tool("readKnowledgeBase", "{\"path\":\"" + kb.repo() + "/../secret.md\"}")
                .tool("deleteEverything", "{}")
                .text("I could not read it.");

        List<ChatEvent> events = ask(model, "Read the secret");

        for (int step = 1; step <= 4; step++) {
            String result = lastToolResponse(model.prompts.get(step).getInstructions()).getResponses().get(0).responseData();
            assertTrue(result.startsWith("Error"), "step " + step + " is a tool error: " + result);
            assertFalse(result.contains("TOP-SECRET-TOKEN"), "nothing outside the repository is read");
        }
        assertEquals(new Done(List.of(), false), events.getLast());
    }

    @Test
    void modelFailureEndsWithErrorEvent() {
        ScriptedChatModel model = new ScriptedChatModel()
                .tool("searchKnowledgeBase", "{\"query\":\"loans\"}")
                .fail(new RuntimeException("I/O error", new ConnectException("Connection refused")));

        List<ChatEvent> events = ask(model, "q");

        ChatEvent last = events.getLast();
        assertInstanceOf(Error.class, last);
        String message = ((Error) last).message();
        assertTrue(message.contains("unreachable") && message.contains("Connection refused"), message);
        assertEquals(1, events.stream().filter(e -> e instanceof Done || e instanceof Error).count());
    }

    @Test
    void readableRedactsTheKey() {
        ScriptedChatModel model = new ScriptedChatModel()
                .fail(new RuntimeException("401 invalid x-api-key: sk-ant-secret-123"));
        ChatProperties anthropic = new ChatProperties(true, "", 0, 0, 0, 0, "anthropic");
        List<ChatEvent> events = kb.service(model, anthropic, "sk-ant-secret-123")
                .chat(List.of(new ChatMessage("user", "q"))).collectList().block();
        String message = ((Error) events.getLast()).message();
        assertFalse(message.contains("sk-ant-secret-123"), message);
        assertTrue(message.contains("[redacted]"), message);
    }

    private static ToolResponseMessage lastToolResponse(List<Message> messages) {
        return (ToolResponseMessage) messages.stream().filter(ToolResponseMessage.class::isInstance)
                .reduce((a, b) -> b).orElseThrow();
    }
}
