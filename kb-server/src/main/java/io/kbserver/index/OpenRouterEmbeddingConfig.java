package io.kbserver.index;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The hosted embedding model, only when {@link EmbeddingProviderEnvironment} selected it. */
@Configuration
@ConditionalOnProperty(name = EmbeddingProviderEnvironment.SELECTOR, havingValue = EmbeddingProviderEnvironment.OPENROUTER)
class OpenRouterEmbeddingConfig {

    @Bean
    EmbeddingModel openRouterEmbeddingModel(KnowledgeIndexProperties properties) {
        KnowledgeIndexProperties.Embeddings embeddings = properties.getEmbeddings();
        return new OpenRouterEmbeddingModel(embeddings.getOpenrouter(), embeddings.openRouterModel());
    }
}
