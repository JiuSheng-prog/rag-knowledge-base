package com.documind.retrieval;

/**
 * 检索索引中的不可变分块快照，不持有 JPA 实体或懒加载关联。
 */
public record ChunkSnapshot(
        long chunkId,
        long documentId,
        String documentName,
        Integer page,
        int chunkIndex,
        String content) {
}
