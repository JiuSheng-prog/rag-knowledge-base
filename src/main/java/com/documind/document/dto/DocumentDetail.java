package com.documind.document.dto;

import java.time.Instant;
import java.util.List;

import com.documind.document.DocumentSource;

public record DocumentDetail(
        Long id,
        String name,
        String contentType,
        long fileSize,
        Integer pageCount,
        int chunkCount,
        DocumentSource source,
        Instant createdAt,
        List<ChunkView> chunks) {
}
