package com.documind.document;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentChunkRepository extends JpaRepository<DocumentChunk, Long> {

    List<DocumentChunk> findByDocumentIdOrderByChunkIndexAsc(Long documentId);

    long countByDocumentId(Long documentId);

    @Query("select chunk from DocumentChunk chunk join fetch chunk.document "
            + "order by chunk.document.id asc, chunk.chunkIndex asc")
    List<DocumentChunk> findAllForIndexing();
}
