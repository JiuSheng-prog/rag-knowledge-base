package com.documind.retrieval;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.documind.retrieval.embedding.EmbeddingService;

/**
 * 一次构建、多次查询的内存检索索引：
 * 1) BM25 关键词召回；2) 归一化向量余弦召回；3) Reciprocal Rank Fusion (RRF) 融合。
 * 索引构建后完全不可变，可以由多个请求线程安全地并发读取。
 */
public final class HybridRetrievalIndex {

    private static final double BM25_K1 = 1.5;
    private static final double BM25_B = 0.75;

    private final List<ChunkSnapshot> chunks;
    private final List<float[]> vectors;
    private final Map<String, List<Posting>> postings;
    private final int[] documentLengths;
    private final double averageDocumentLength;
    private final EmbeddingService embeddingService;
    private final int candidateK;
    private final int rrfK;
    private final double minVectorSimilarity;

    public HybridRetrievalIndex(
            List<ChunkSnapshot> chunks,
            EmbeddingService embeddingService,
            int candidateK,
            int rrfK,
            double minVectorSimilarity) {
        if (candidateK < 1 || rrfK < 1) {
            throw new IllegalArgumentException("candidateK 与 rrfK 必须大于 0");
        }
        if (minVectorSimilarity < 0.0 || minVectorSimilarity > 1.0) {
            throw new IllegalArgumentException("minVectorSimilarity 必须在 0 到 1 之间");
        }
        this.chunks = List.copyOf(chunks);
        this.embeddingService = embeddingService;
        this.candidateK = candidateK;
        this.rrfK = rrfK;
        this.minVectorSimilarity = minVectorSimilarity;

        int documentCount = this.chunks.size();
        this.documentLengths = new int[documentCount];
        this.postings = new HashMap<>();
        for (int documentIndex = 0; documentIndex < documentCount; documentIndex++) {
            List<String> tokens = TextTokenizer.tokenize(this.chunks.get(documentIndex).content());
            this.documentLengths[documentIndex] = tokens.size();
            Map<String, Integer> termFrequencies = new HashMap<>();
            for (String token : tokens) {
                termFrequencies.merge(token, 1, Integer::sum);
            }
            for (Map.Entry<String, Integer> entry : termFrequencies.entrySet()) {
                this.postings.computeIfAbsent(entry.getKey(), ignored -> new ArrayList<>())
                        .add(new Posting(documentIndex, entry.getValue()));
            }
        }
        int totalLength = Arrays.stream(this.documentLengths).sum();
        this.averageDocumentLength = documentCount == 0 || totalLength == 0
                ? 1.0
                : (double) totalLength / documentCount;

        List<String> contents = this.chunks.stream().map(ChunkSnapshot::content).toList();
        List<float[]> computedVectors = embeddingService.embedAll(contents);
        if (computedVectors.size() != documentCount) {
            throw new IllegalStateException("向量服务返回的向量数量与分块数量不一致");
        }
        List<float[]> normalizedVectors = new ArrayList<>(documentCount);
        for (float[] vector : computedVectors) {
            normalizedVectors.add(normalizeCopy(vector));
        }
        this.vectors = List.copyOf(normalizedVectors);
    }

    /**
     * 混合检索入口：两路各召回 candidateK 个候选后按 RRF 融合，返回前 topK 个结果。
     */
    public List<SearchHit> search(String query, int topK) {
        if (query == null || query.isBlank() || topK <= 0 || chunks.isEmpty()) {
            return List.of();
        }
        int recallLimit = Math.max(candidateK, topK);
        List<WeightedChunk> keywordHits = bm25Search(query, recallLimit);
        List<WeightedChunk> vectorHits = vectorSearch(query, recallLimit);
        if (keywordHits.isEmpty() && vectorHits.isEmpty()) {
            return List.of();
        }

        int documentCount = chunks.size();
        boolean[] keywordFound = new boolean[documentCount];
        boolean[] vectorFound = new boolean[documentCount];
        double[] keywordScores = new double[documentCount];
        double[] vectorScores = new double[documentCount];
        int[] keywordRanks = new int[documentCount];
        int[] vectorRanks = new int[documentCount];
        Arrays.fill(keywordRanks, Integer.MAX_VALUE);
        Arrays.fill(vectorRanks, Integer.MAX_VALUE);
        double[] fusedScores = new double[documentCount];
        Set<Integer> candidateIndexes = new HashSet<>();

        for (int i = 0; i < keywordHits.size(); i++) {
            WeightedChunk hit = keywordHits.get(i);
            keywordFound[hit.index()] = true;
            keywordScores[hit.index()] = hit.score();
            keywordRanks[hit.index()] = i + 1;
            fusedScores[hit.index()] += 1.0 / (rrfK + i + 1);
            candidateIndexes.add(hit.index());
        }
        for (int i = 0; i < vectorHits.size(); i++) {
            WeightedChunk hit = vectorHits.get(i);
            vectorFound[hit.index()] = true;
            vectorScores[hit.index()] = hit.score();
            vectorRanks[hit.index()] = i + 1;
            fusedScores[hit.index()] += 1.0 / (rrfK + i + 1);
            candidateIndexes.add(hit.index());
        }

        List<Integer> orderedIndexes = new ArrayList<>(candidateIndexes);
        orderedIndexes.sort((left, right) -> {
            int byFusedScore = Double.compare(fusedScores[right], fusedScores[left]);
            if (byFusedScore != 0) {
                return byFusedScore;
            }
            int byKeywordRank = Integer.compare(keywordRanks[left], keywordRanks[right]);
            if (byKeywordRank != 0) {
                return byKeywordRank;
            }
            int byVectorRank = Integer.compare(vectorRanks[left], vectorRanks[right]);
            if (byVectorRank != 0) {
                return byVectorRank;
            }
            return Long.compare(chunks.get(left).chunkId(), chunks.get(right).chunkId());
        });

        List<SearchHit> results = new ArrayList<>(Math.min(topK, orderedIndexes.size()));
        for (int index : orderedIndexes) {
            if (results.size() >= topK) {
                break;
            }
            results.add(new SearchHit(
                    chunks.get(index),
                    fusedScores[index],
                    keywordFound[index] ? keywordScores[index] : null,
                    vectorFound[index] ? vectorScores[index] : null));
        }
        return List.copyOf(results);
    }

    private List<WeightedChunk> bm25Search(String query, int limit) {
        List<String> queryTokens = new ArrayList<>(new LinkedHashSet<>(TextTokenizer.tokenize(query)));
        if (queryTokens.isEmpty() || chunks.isEmpty()) {
            return List.of();
        }
        int documentCount = chunks.size();
        double[] scores = new double[documentCount];
        boolean[] matched = new boolean[documentCount];

        for (String token : queryTokens) {
            List<Posting> tokenPostings = postings.get(token);
            if (tokenPostings == null || tokenPostings.isEmpty()) {
                continue;
            }
            int documentFrequency = tokenPostings.size();
            double idf = Math.log(1.0 + (documentCount - documentFrequency + 0.5) / (documentFrequency + 0.5));
            for (Posting posting : tokenPostings) {
                double tf = posting.termFrequency();
                double lengthNorm = 1.0 - BM25_B + BM25_B * documentLengths[posting.documentIndex()] / averageDocumentLength;
                double contribution = idf * (tf * (BM25_K1 + 1.0)) / (tf + BM25_K1 * lengthNorm);
                scores[posting.documentIndex()] += contribution;
                matched[posting.documentIndex()] = true;
            }
        }

        return topWeighted(scores, matched, limit);
    }

    private List<WeightedChunk> vectorSearch(String query, int limit) {
        float[] queryVector = normalizeCopy(embeddingService.embed(query));
        boolean queryIsZero = isZero(queryVector);
        if (queryIsZero) {
            return List.of();
        }
        double[] scores = new double[chunks.size()];
        boolean[] matched = new boolean[chunks.size()];
        for (int i = 0; i < chunks.size(); i++) {
            double similarity = cosine(queryVector, vectors.get(i));
            if (similarity > 0.0 && similarity >= minVectorSimilarity) {
                scores[i] = similarity;
                matched[i] = true;
            }
        }
        return topWeighted(scores, matched, limit);
    }

    private List<WeightedChunk> topWeighted(double[] scores, boolean[] matched, int limit) {
        List<Integer> indexes = new ArrayList<>();
        for (int i = 0; i < scores.length; i++) {
            if (matched[i]) {
                indexes.add(i);
            }
        }
        indexes.sort((left, right) -> {
            int byScore = Double.compare(scores[right], scores[left]);
            if (byScore != 0) {
                return byScore;
            }
            return Long.compare(chunks.get(left).chunkId(), chunks.get(right).chunkId());
        });
        List<WeightedChunk> results = new ArrayList<>(Math.min(limit, indexes.size()));
        for (int index : indexes) {
            if (results.size() >= limit) {
                break;
            }
            results.add(new WeightedChunk(index, scores[index]));
        }
        return results;
    }

    private static double cosine(float[] left, float[] right) {
        if (left.length != right.length) {
            throw new IllegalStateException("查询向量维度与索引向量维度不一致，请清理数据后重新构建索引");
        }
        double dot = 0.0;
        for (int i = 0; i < left.length; i++) {
            dot += left[i] * right[i];
        }
        return Math.max(-1.0, Math.min(1.0, dot));
    }

    private static float[] normalizeCopy(float[] source) {
        if (source == null || source.length == 0) {
            return new float[0];
        }
        float[] copy = source.clone();
        double sumOfSquares = 0.0;
        for (float value : copy) {
            sumOfSquares += value * value;
        }
        if (sumOfSquares == 0.0) {
            return copy;
        }
        float norm = (float) Math.sqrt(sumOfSquares);
        for (int i = 0; i < copy.length; i++) {
            copy[i] = copy[i] / norm;
        }
        return copy;
    }

    private static boolean isZero(float[] vector) {
        for (float value : vector) {
            if (value != 0.0f) {
                return false;
            }
        }
        return true;
    }

    private record Posting(int documentIndex, int termFrequency) {
    }

    /**
     * 某个召回器内部的排序结果。index 是 chunks 列表下标，score 为 BM25 分或余弦相似度。
     */
    record WeightedChunk(int index, double score) {
    }
}
