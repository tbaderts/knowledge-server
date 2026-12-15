package io.kbserver.chat;

import java.util.List;

import io.kbserver.docs.DocumentRepository;
import io.kbserver.kb.KnowledgeBaseTools;
import io.kbserver.kb.RelatedKnowledgeTool;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The chat service, with the knowledge base tools the MCP server exposes (without the ping health check). */
@Configuration
public class ChatConfig {

    @Bean
    public KnowledgeChatService knowledgeChatService(ObjectProvider<ChatModel> chatModel,
                                                     KnowledgeBaseTools knowledgeBaseTools,
                                                     RelatedKnowledgeTool relatedKnowledgeTool,
                                                     DocumentRepository documentRepository,
                                                     ChatProperties properties,
                                                     @Value("${spring.ai.anthropic.api-key:}") String anthropicKey) {
        var tools = MethodToolCallbackProvider.builder()
                .toolObjects(knowledgeBaseTools, relatedKnowledgeTool)
                .build()
                .getToolCallbacks();
        return new KnowledgeChatService(chatModel, List.of(tools), documentRepository, properties, anthropicKey);
    }

    /** Drops any log line that would carry the Anthropic API key; inactive without a key. */
    @Bean
    public ApiKeyLogGuard anthropicKeyLogGuard(@Value("${spring.ai.anthropic.api-key:}") String anthropicKey) {
        return new ApiKeyLogGuard(anthropicKey);
    }
}
