package com.documind.retrieval;

/**
 * 混合检索命中项。score 为 RRF 融合分，bm25Score / vectorScore 仅在该分块被对应召回器命中时非空。
 */
public record SearchHit(
        ChunkSnapshot chunk,
        double score,
        Double bm25Score,
        Double vectorScore) {
}
