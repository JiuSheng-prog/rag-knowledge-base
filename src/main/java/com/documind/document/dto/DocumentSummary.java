package com.documind.document.dto;

import java.time.Instant;

import com.documind.document.DocumentSource;

public record DocumentSummary(
        Long id,
        String name,
        String contentType,
        long fileSize,
        Integer pageCount,
        int chunkCount,
        DocumentSource source,
        Instant createdAt) {
}
