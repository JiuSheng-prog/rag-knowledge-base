package com.documind.document.dto;

public record ChunkView(
        Long id,
        int chunkIndex,
        Integer page,
        String content) {
}
