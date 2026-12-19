package com.documind.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 检索与问答相关参数。
 */
@ConfigurationProperties(prefix = "app.rag")
public record RagProperties(
        int topK,
        int candidateK,
        int rrfK,
        int historyMessages,
        double minVectorSimilarity) {

    public RagProperties {
        if (topK < 1) {
            throw new IllegalArgumentException("app.rag.top-k 必须大于 0");
        }
        if (candidateK < topK) {
            throw new IllegalArgumentException("app.rag.candidate-k 不能小于 top-k");
        }
        if (rrfK < 1) {
            throw new IllegalArgumentException("app.rag.rrf-k 必须大于 0");
        }
        if (historyMessages < 0) {
            throw new IllegalArgumentException("app.rag.history-messages 不能为负数");
        }
        if (minVectorSimilarity < 0.0 || minVectorSimilarity > 1.0) {
            throw new IllegalArgumentException("app.rag.min-vector-similarity 必须在 0 到 1 之间");
        }
    }
}
