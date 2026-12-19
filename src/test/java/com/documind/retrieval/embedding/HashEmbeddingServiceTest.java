package com.documind.retrieval.embedding;

import java.util.Arrays;
import java.util.List;

import com.documind.retrieval.TextTokenizer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class HashEmbeddingServiceTest {

    private final HashEmbeddingService embeddingService = new HashEmbeddingService(256);

    @Test
    void tokenizerProducesChineseBigramsAndLowercaseWords() {
        List<String> tokens = TextTokenizer.tokenize("员工年假 5 天，GPT-4");

        assertThat(tokens).contains("员工", "工年", "年假", "5", "天", "gpt", "4");
        assertThat(tokens).doesNotContain("员工年假");
    }

    @Test
    void embeddingIsDeterministic256DimensionalAndL2Normalized() {
        String text = "员工依法享有带薪年假，年假申请应至少提前3个工作日提交。";

        float[] first = embeddingService.embed(text);
        float[] second = embeddingService.embed(text);
        float[] different = embeddingService.embed("密码长度不得少于12位。");

        assertThat(first).hasSize(256);
        assertArrayEquals(first, second);
        assertFalse(Arrays.equals(first, different));

        double sumOfSquares = 0.0;
        for (float value : first) {
            sumOfSquares += value * value;
        }
        assertThat(Math.sqrt(sumOfSquares)).isCloseTo(1.0, within(1e-5));
        assertThat(embeddingService.providerName()).isEqualTo("hash");
    }

    @Test
    void embeddingOfBlankTextIsZeroVector() {
        float[] vector = embeddingService.embed("  ");

        assertThat(vector).hasSize(256);
        assertThat(vector).containsOnly(0.0f);
    }
}
