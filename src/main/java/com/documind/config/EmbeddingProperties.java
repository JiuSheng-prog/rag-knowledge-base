package com.documind.config;

import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 向量化方式配置。hash 为离线确定性实现，openai 使用 OpenAI 兼容 /embeddings 接口。
 */
@ConfigurationProperties(prefix = "app.embedding")
public record EmbeddingProperties(String provider, String model, int dimensions) {

    public EmbeddingProperties {
        provider = (provider == null || provider.isBlank())
                ? "hash"
                : provider.trim().toLowerCase(Locale.ROOT);
        model = model == null ? "" : model.trim();
        if (dimensions <= 0) {
            dimensions = 256;
        }
    }
}
