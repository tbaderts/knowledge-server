package io.kbserver.kb;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.kbserver.tools.HealthTools;

/** Registers the MCP tools: the knowledge base tools and the ping health check. */
@Configuration
public class McpToolsConfig {

    @Bean
    public ToolCallbackProvider tools(KnowledgeBaseTools knowledgeBaseTools, HealthTools healthTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(knowledgeBaseTools, healthTools)
                .build();
    }
}
