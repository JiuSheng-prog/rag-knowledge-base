package com.documind.config;

import com.documind.retrieval.embedding.EmbeddingService;
import com.documind.retrieval.embedding.HashEmbeddingService;
import com.documind.retrieval.embedding.OpenAiEmbeddingService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class EmbeddingConfig {

    @Bean
    public EmbeddingService embeddingService(
            EmbeddingProperties embeddingProperties,
            LlmProperties llmProperties,
            RestClient.Builder restClientBuilder) {
        return switch (embeddingProperties.provider()) {
            case "hash" -> new HashEmbeddingService(embeddingProperties.dimensions());
            case "openai" -> new OpenAiEmbeddingService(restClientBuilder, llmProperties, embeddingProperties);
            default -> throw new IllegalStateException(
                    "不支持的 app.embedding.provider：" + embeddingProperties.provider() + "（可选 hash 或 openai）");
        };
    }
}
