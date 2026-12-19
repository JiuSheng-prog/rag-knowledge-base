package com.documind.document.chunking;

import java.util.ArrayList;
import java.util.List;

import com.documind.config.ChunkingProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 中文友好的分块器。
 * <p>
 * 优先在段落、换行、句号/问号/感叹号/分号等边界切分，按目标长度（默认 500-800 字符）贪心组装，
 * 相邻分块保留约 100 字符的尾部重叠。只有单句长度超过分块上限时才会在句内退回逗号等次级边界或硬切。
 * 分块结果只依赖输入文本与构造参数，便于单元测试。
 */
@Component
public class ChineseTextChunker {

    private static final int OVERLAP_TOLERANCE = 20;

    private final int minChars;
    private final int maxChars;
    private final int overlapChars;
    private final int minOverlapChars;
    private final int maxOverlapChars;
    private final int maxAtomChars;

    @Autowired
    public ChineseTextChunker(ChunkingProperties properties) {
        this(properties.minChars(), properties.maxChars(), properties.overlapChars());
    }

    /**
     * 供单元测试与算法复用直接构造。
     */
    public ChineseTextChunker(int minChars, int maxChars, int overlapChars) {
        if (minChars < 1) {
            throw new IllegalArgumentException("minChars 必须大于 0");
        }
        if (maxChars < minChars) {
            throw new IllegalArgumentException("maxChars 不能小于 minChars");
        }
        if (overlapChars < 0 || overlapChars >= minChars) {
            throw new IllegalArgumentException("overlapChars 必须大于等于 0 且小于 minChars");
        }
        if (maxChars - overlapChars < 2) {
            throw new IllegalArgumentException("maxChars 与 overlapChars 的差值至少为 2");
        }
        this.minChars = minChars;
        this.maxChars = maxChars;
        this.overlapChars = overlapChars;
        // 重叠优先取完整句子单元，并在目标值上下 20 个字符内选择；默认即 80–120 字符。
        int effectiveMaxOverlap = overlapChars == 0
                ? 0
                : Math.min(overlapChars + OVERLAP_TOLERANCE, Math.max(0, maxChars - 3));
        this.maxOverlapChars = effectiveMaxOverlap;
        this.minOverlapChars = overlapChars == 0
                ? 0
                : Math.min(Math.max(0, overlapChars - OVERLAP_TOLERANCE), effectiveMaxOverlap);
        // 为分块前缀重叠和段落/换行分隔符预留空间，确保任何单元都能与最长的重叠前缀一起放入分块。
        this.maxAtomChars = Math.max(1, maxChars - effectiveMaxOverlap - 2);
    }

    public List<String> chunk(String text) {
        List<TextSegmenter.TextUnit> units = capOversizedUnits(TextSegmenter.segment(text));
        if (units.isEmpty()) {
            return List.of();
        }

        List<String> chunks = new ArrayList<>();
        String overlap = "";
        int index = 0;
        while (index < units.size()) {
            StringBuilder current = new StringBuilder(overlap);
            int added = 0;
            while (index < units.size()) {
                TextSegmenter.TextUnit unit = units.get(index);

                // 极端情况下，完整重叠前缀加下一个单元会超出上限时，为当前分块放弃重叠前缀，保证算法向前推进。
                if (added == 0 && current.length() > 0) {
                    String candidateSeparator = current.length() == 0
                            ? ""
                            : TextSegmenter.separator(unit.breakBefore());
                    if (current.length() + candidateSeparator.length() + unit.text().length() > maxChars) {
                        current.setLength(0);
                    }
                }

                String separator = current.length() == 0 ? "" : TextSegmenter.separator(unit.breakBefore());
                boolean wouldExceed = current.length() + separator.length() + unit.text().length() > maxChars;
                if (wouldExceed && added > 0) {
                    break;
                }
                current.append(separator).append(unit.text());
                index++;
                added++;
                if (current.length() >= minChars) {
                    break;
                }
            }

            if (added == 0) {
                // 防御性分支：理论上 capOversizedUnits 已保证单个单元可放入，这里避免任何死循环。
                break;
            }

            String content = current.toString().strip();
            if (!content.isEmpty()) {
                chunks.add(content);
                overlap = tailForOverlap(content);
            }
        }
        return List.copyOf(chunks);
    }

    private List<TextSegmenter.TextUnit> capOversizedUnits(List<TextSegmenter.TextUnit> units) {
        List<TextSegmenter.TextUnit> capped = new ArrayList<>();
        for (TextSegmenter.TextUnit unit : units) {
            if (unit.text().length() <= maxAtomChars) {
                capped.add(unit);
                continue;
            }
            String remaining = unit.text();
            int breakBefore = unit.breakBefore();
            boolean firstPiece = true;
            while (!remaining.isEmpty()) {
                remaining = remaining.stripLeading();
                if (remaining.isEmpty()) {
                    break;
                }
                int end = splitPosition(remaining);
                String piece = remaining.substring(0, end).strip();
                if (!piece.isEmpty()) {
                    capped.add(new TextSegmenter.TextUnit(piece, firstPiece ? breakBefore : TextSegmenter.NO_BREAK));
                    firstPiece = false;
                }
                remaining = remaining.substring(end);
            }
        }
        return capped;
    }

    private int splitPosition(String text) {
        if (text.length() <= maxAtomChars) {
            return text.length();
        }
        int end = maxAtomChars;
        int lowerBound = Math.max(1, maxAtomChars * 3 / 5);
        for (int i = end; i > lowerBound; i--) {
            if (isSoftBreak(text.charAt(i - 1))) {
                return i;
            }
        }
        return end;
    }

    private static boolean isSoftBreak(char value) {
        return switch (value) {
            case '。', '！', '？', '!', '?', '；', ';', '，', ',', '、', '：', ':', ' ', '\t', '\n' -> true;
            default -> false;
        };
    }

    /**
     * 选择下一个分块的前缀重叠。
     * 优先取当前分块末尾若干个完整句子单元，使重叠长度落在
     * [overlapChars - 20, overlapChars + 20] 内并尽量接近 overlapChars；
     * 如果末尾是超长句、找不到这样的整句边界，则退回固定长度的字符尾部重叠。
     */
    private String tailForOverlap(String content) {
        if (overlapChars == 0 || content.isEmpty()) {
            return "";
        }
        int maximum = Math.min(content.length(), maxOverlapChars);
        if (maximum < minOverlapChars) {
            return characterTail(content);
        }

        int cursor = 0;
        int bestStart = -1;
        int bestLength = -1;
        int bestDistance = Integer.MAX_VALUE;
        for (TextSegmenter.TextUnit unit : TextSegmenter.segment(content)) {
            int unitStart = content.indexOf(unit.text(), cursor);
            if (unitStart < 0) {
                return characterTail(content);
            }
            cursor = unitStart + unit.text().length();
            int suffixLength = content.length() - unitStart;
            if (suffixLength < minOverlapChars || suffixLength > maximum) {
                continue;
            }
            int distance = Math.abs(suffixLength - overlapChars);
            if (distance < bestDistance || (distance == bestDistance && suffixLength > bestLength)) {
                bestStart = unitStart;
                bestLength = suffixLength;
                bestDistance = distance;
            }
        }
        if (bestStart >= 0) {
            return content.substring(bestStart);
        }
        return characterTail(content);
    }

    private String characterTail(String content) {
        int start = Math.max(0, content.length() - overlapChars);
        String tail = content.substring(start);
        while (!tail.isEmpty() && Character.isWhitespace(tail.charAt(0))) {
            tail = tail.substring(1);
        }
        return tail;
    }
}
