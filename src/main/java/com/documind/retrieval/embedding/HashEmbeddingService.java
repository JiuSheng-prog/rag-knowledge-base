package com.documind.retrieval.embedding;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.documind.retrieval.TextTokenizer;

/**
 * 离线确定性 Hash Embedding：对分词结果做 FNV-1a 哈希，带符号累加到固定维度，并做 L2 归一化。
 * 同一文本在任意环境得到完全相同的向量，不产生任何网络调用。
 */
public final class HashEmbeddingService implements EmbeddingService {

    private final int dimensions;

    public HashEmbeddingService(int dimensions) {
        if (dimensions <= 0) {
            throw new IllegalArgumentException("向量维度必须大于 0");
        }
        this.dimensions = dimensions;
    }

    @Override
    public String providerName() {
        return "hash";
    }

    @Override
    public float[] embed(String text) {
        float[] vector = new float[dimensions];
        List<String> tokens = TextTokenizer.tokenize(text);
        for (String token : tokens) {
            String feature = featureKey(token);
            int hash = fnv1a(feature);
            int index = Math.floorMod(hash, dimensions);
            int sign = ((hash >>> 16) & 1) == 0 ? 1 : -1;
            vector[index] += sign;
        }
        normalizeInPlace(vector);
        return vector;
    }

    private static String featureKey(String token) {
        boolean han = Character.UnicodeScript.of(token.codePointAt(0)) == Character.UnicodeScript.HAN;
        return (han ? "zh:" : "word:") + token;
    }

    private static int fnv1a(String value) {
        int hash = 0x811c9dc5;
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xff);
            hash *= 0x01000193;
        }
        return hash;
    }

    private static void normalizeInPlace(float[] vector) {
        double sumOfSquares = 0.0;
        for (float value : vector) {
            sumOfSquares += value * value;
        }
        if (sumOfSquares == 0.0) {
            return;
        }
        float norm = (float) Math.sqrt(sumOfSquares);
        for (int i = 0; i < vector.length; i++) {
            vector[i] = vector[i] / norm;
        }
    }
}
