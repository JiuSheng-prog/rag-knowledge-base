package com.documind.retrieval;

/**
 * 返回给前端的证据项。citationNo 与回答中的 [n] 引用编号一一对应，score 为 RRF 融合分。
 */
public record RetrievedItem(
        int citationNo,
        long chunkId,
        long documentId,
        String documentName,
        Integer page,
        int chunkIndex,
        String snippet,
        double score,
        Double bm25Score,
        Double vectorScore) {
}
