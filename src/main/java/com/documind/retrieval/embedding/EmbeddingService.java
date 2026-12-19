package com.documind.retrieval.embedding;

import java.util.ArrayList;
import java.util.List;

/**
 * 向量化扩展点。默认实现为离线 HashEmbeddingService，可切换为 OpenAI 兼容 Embedding 接口。
 */
public interface EmbeddingService {

    String providerName();

    float[] embed(String text);

    /**
     * 批量向量化。默认逐个调用 embed，OpenAI 实现可覆盖为批量请求。
     */
    default List<float[]> embedAll(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            vectors.add(embed(text));
        }
        return vectors;
    }
}
