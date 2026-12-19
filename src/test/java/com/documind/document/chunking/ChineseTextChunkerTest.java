package com.documind.document.chunking;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChineseTextChunkerTest {

    private final ChineseTextChunker chunker = new ChineseTextChunker(500, 800, 100);

    @Test
    void splitsAtChineseSentenceBoundariesWithConfiguredOverlap() {
        List<String> sentences = new ArrayList<>();
        for (int i = 1; i <= 40; i++) {
            sentences.add("第" + i + "条规定：员工办理第" + i
                    + "类事项时，应先向直属主管提交申请，并在两个工作日内完成复核。");
        }
        String text = String.join("", sentences);

        List<String> chunks = chunker.chunk(text);

        assertThat(chunks).hasSizeGreaterThanOrEqualTo(3);
        for (String chunk : chunks) {
            assertThat(chunk.length()).isLessThanOrEqualTo(800);
            assertThat(chunk).endsWith("。");
        }
        for (int i = 0; i < chunks.size() - 1; i++) {
            assertThat(chunks.get(i).length()).isGreaterThanOrEqualTo(500);
        }
        for (int i = 1; i < chunks.size(); i++) {
            String previous = chunks.get(i - 1);
            String current = chunks.get(i);
            int overlapLength = boundaryOverlapLength(previous, current);
            assertThat(overlapLength)
                    .as("相邻分块应保留 80–120 字符并且落在句子边界上的重叠")
                    .isBetween(80, 120);
            char separatorBeforeOverlap = previous.charAt(previous.length() - overlapLength - 1);
            assertThat(separatorBeforeOverlap).isIn('。', '；', '！', '？');
        }
        String joined = String.join("", chunks);
        for (String sentence : sentences) {
            assertThat(joined).contains(sentence);
        }
    }

    @Test
    void hardSplitsOversizedSentenceWithoutExceedingMaximumLength() {
        String text = "甲".repeat(1900);

        List<String> chunks = chunker.chunk(text);

        assertThat(chunks).hasSizeGreaterThanOrEqualTo(3);
        for (String chunk : chunks) {
            assertThat(chunk.length()).isBetween(1, 800);
        }
        for (int i = 1; i < chunks.size(); i++) {
            String previousTail = chunks.get(i - 1).substring(chunks.get(i - 1).length() - 100);
            assertThat(chunks.get(i)).startsWith(previousTail);
        }
    }

    @Test
    void preservesParagraphBreaksWhenPackingText() {
        ChineseTextChunker smallChunker = new ChineseTextChunker(80, 200, 20);
        String text = "第一段说明考勤打卡要求。员工每个工作日上下班各打卡一次。\n\n"
                + "第二段说明请假审批要求。请假一天以内由直属主管审批。\n\n"
                + "第三段说明报销发票要求。发票抬头必须为公司全称。";

        List<String> chunks = smallChunker.chunk(text);

        assertThat(chunks).isNotEmpty();
        assertThat(String.join("", chunks)).contains("\n\n");
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.length()).isLessThanOrEqualTo(200));
    }

    @Test
    void returnsEmptyListForNullOrBlankText() {
        assertThat(chunker.chunk(null)).isEmpty();
        assertThat(chunker.chunk(" \n\t ")).isEmpty();
    }

    private static int boundaryOverlapLength(String previous, String current) {
        int maximum = Math.min(120, previous.length());
        for (int length = 80; length <= maximum; length++) {
            if (current.startsWith(previous.substring(previous.length() - length))) {
                return length;
            }
        }
        return -1;
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThatThrownBy(() -> new ChineseTextChunker(100, 80, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChineseTextChunker(500, 800, 500))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
