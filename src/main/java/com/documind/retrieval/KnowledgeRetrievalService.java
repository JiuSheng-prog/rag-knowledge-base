package com.documind.retrieval;

import java.util.ArrayList;
import java.util.List;

import com.documind.config.RagProperties;
import com.documind.document.DocumentChangedEvent;
import com.documind.document.DocumentChunk;
import com.documind.document.DocumentChunkRepository;
import com.documind.retrieval.embedding.EmbeddingService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 检索门面：负责从数据库构建内存索引、缓存索引、失效索引，以及把检索命中映射为带引用编号的证据。
 * 文档在事务中变更并提交后，通过事件自动清空缓存，下一次检索会重新构建索引。
 */
@Service
public class KnowledgeRetrievalService {

    private final DocumentChunkRepository chunkRepository;
    private final EmbeddingService embeddingService;
    private final RagProperties ragProperties;
    private volatile HybridRetrievalIndex index;

    public KnowledgeRetrievalService(
            DocumentChunkRepository chunkRepository,
            EmbeddingService embeddingService,
            RagProperties ragProperties) {
        this.chunkRepository = chunkRepository;
        this.embeddingService = embeddingService;
        this.ragProperties = ragProperties;
    }

    @Transactional(readOnly = true)
    public List<RetrievedItem> retrieve(String query, Integer requestedTopK) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        int topK = requestedTopK == null ? ragProperties.topK() : requestedTopK;
        if (topK <= 0) {
            return List.of();
        }
        List<SearchHit> hits = getIndex().search(query.strip(), topK);
        List<RetrievedItem> items = new ArrayList<>(hits.size());
        int citationNo = 1;
        for (SearchHit hit : hits) {
            ChunkSnapshot chunk = hit.chunk();
            items.add(new RetrievedItem(
                    citationNo++,
                    chunk.chunkId(),
                    chunk.documentId(),
                    chunk.documentName(),
                    chunk.page(),
                    chunk.chunkIndex(),
                    chunk.content(),
                    round(hit.score()),
                    hit.bm25Score() == null ? null : round(hit.bm25Score()),
                    hit.vectorScore() == null ? null : round(hit.vectorScore())));
        }
        return List.copyOf(items);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDocumentChanged(DocumentChangedEvent event) {
        invalidateIndex();
    }

    public synchronized void invalidateIndex() {
        this.index = null;
    }

    private synchronized HybridRetrievalIndex getIndex() {
        HybridRetrievalIndex current = this.index;
        if (current != null) {
            return current;
        }
        List<DocumentChunk> chunks = chunkRepository.findAllForIndexing();
        List<ChunkSnapshot> snapshots = chunks.stream()
                .map(chunk -> new ChunkSnapshot(
                        chunk.getId(),
                        chunk.getDocument().getId(),
                        chunk.getDocument().getName(),
                        chunk.getPageNumber(),
                        chunk.getChunkIndex(),
                        chunk.getContent()))
                .toList();
        HybridRetrievalIndex built = new HybridRetrievalIndex(
                snapshots,
                embeddingService,
                ragProperties.candidateK(),
                ragProperties.rrfK(),
                ragProperties.minVectorSimilarity());
        this.index = built;
        return built;
    }

    private static double round(double value) {
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }
}
