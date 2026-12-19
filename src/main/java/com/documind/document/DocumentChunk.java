package com.documind.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "document_chunks", indexes = {
        @Index(name = "idx_chunks_document", columnList = "document_id"),
        @Index(name = "idx_chunks_document_order", columnList = "document_id, chunk_index")
})
public class DocumentChunk {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private Document document;

    @Column(name = "chunk_index", nullable = false)
    private int chunkIndex;

    @Column(name = "page_number")
    private Integer pageNumber;

    @Lob
    @Column(nullable = false)
    private String content;

    protected DocumentChunk() {
    }

    public DocumentChunk(int chunkIndex, Integer pageNumber, String content) {
        this.chunkIndex = chunkIndex;
        this.pageNumber = pageNumber;
        this.content = content;
    }

    void setDocument(Document document) {
        this.document = document;
    }

    public Long getId() {
        return id;
    }

    public Document getDocument() {
        return document;
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public String getContent() {
        return content;
    }
}
