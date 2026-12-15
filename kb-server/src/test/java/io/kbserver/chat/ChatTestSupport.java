package io.kbserver.chat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.kbserver.docs.ConceptLinks;
import io.kbserver.docs.ConceptRelations;
import io.kbserver.docs.DocumentRepository;
import io.kbserver.docs.MarkdownParser;
import io.kbserver.docs.RepositoryProperties;
import io.kbserver.index.IndexTestSupport;
import io.kbserver.index.KnowledgeIndexProperties;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.index.SectionChunker;
import io.kbserver.kb.KnowledgeBaseTools;
import io.kbserver.kb.RelatedKnowledgeTool;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;

/** A small lending-library repository under {@code <root>/library} with the real tools over it. */
record ChatTestSupport(String repo, DocumentRepository documents, List<ToolCallback> tools) {

    static ChatTestSupport sampleRepository(Path root) throws IOException {
        Path dir = Files.createDirectories(root.resolve("library"));
        Files.writeString(dir.resolve("lifecycle.md"), """
                # Loan Lifecycle

                **Status:** Complete

                Describes how loans move through their lifecycle states.

                ## Renewal

                A renewal request moves the loan to PendingRenewal until the lending branch
                confirms it, after which it gets its new due date.
                """);
        Files.writeString(dir.resolve("fees.md"), """
                # Late Fees

                Overdue loans accrue a late fee per day after the grace period.
                """);
        MarkdownParser parser = new MarkdownParser();
        DocumentRepository documents = new DocumentRepository(RepositoryProperties.of(dir.toString()), parser);
        KnowledgeIndexProperties properties = IndexTestSupport.bm25OnlyProperties();
        properties.setMinSectionChars(40);
        ConceptLinks links = new ConceptLinks(documents);
        ConceptRelations relations = new ConceptRelations(documents);
        KnowledgeIndexService index = new KnowledgeIndexService(documents, new SectionChunker(parser, properties),
                IndexTestSupport.disabledEmbeddings(properties), links, relations);
        index.rebuild();
        KnowledgeBaseTools tools = new KnowledgeBaseTools(index, documents, parser, links, relations);
        List<ToolCallback> callbacks = List.of(MethodToolCallbackProvider.builder()
                .toolObjects(tools, new RelatedKnowledgeTool(relations)).build().getToolCallbacks());
        return new ChatTestSupport("library", documents, callbacks);
    }

    KnowledgeChatService service(ChatModel model, ChatProperties properties) {
        return service(model, properties, "");
    }

    KnowledgeChatService service(ChatModel model, ChatProperties properties, String anthropicKey) {
        return new KnowledgeChatService(provider(model), tools, documents, properties, anthropicKey);
    }

    static ObjectProvider<ChatModel> provider(ChatModel model) {
        return new ObjectProvider<>() {
            @Override
            public ChatModel getObject(Object... args) {
                if (model == null) {
                    throw new IllegalStateException("no chat model");
                }
                return model;
            }

            @Override
            public ChatModel getIfAvailable() {
                return model;
            }
        };
    }
}
