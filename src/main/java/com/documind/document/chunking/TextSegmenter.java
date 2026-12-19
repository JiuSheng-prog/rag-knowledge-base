package com.documind.document.chunking;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 将文档拆成保留边界的文本单元：优先按段落、换行切分，再在行内按句号、问号、感叹号、分号切分。
 * 返回的 TextUnit 记录了它与前一个单元之间应当插入的间隔，便于在拼接分块时保留原文结构。
 */
public final class TextSegmenter {

    public static final int NO_BREAK = 0;
    public static final int SPACE_BREAK = 1;
    public static final int LINE_BREAK = 2;
    public static final int PARAGRAPH_BREAK = 3;

    private static final Pattern PARAGRAPH_SEPARATOR = Pattern.compile("\\n[ \\t]*\\n+");
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[。！？!?；;])|(?<=\\.)(?=\\s)");

    private TextSegmenter() {
    }

    public static List<TextUnit> segment(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] paragraphs = PARAGRAPH_SEPARATOR.split(normalized);
        List<TextUnit> units = new ArrayList<>();

        for (String paragraph : paragraphs) {
            String strippedParagraph = paragraph.strip();
            if (strippedParagraph.isEmpty()) {
                continue;
            }
            String[] lines = strippedParagraph.split("\\n");
            boolean firstLineInParagraph = true;
            for (String line : lines) {
                String strippedLine = line.strip();
                if (strippedLine.isEmpty()) {
                    continue;
                }
                String[] pieces = SENTENCE_BOUNDARY.split(strippedLine);
                boolean firstSentenceInLine = true;
                String previousSentence = null;
                for (String piece : pieces) {
                    String sentence = piece.strip();
                    if (sentence.isEmpty()) {
                        continue;
                    }
                    int breakBefore;
                    if (units.isEmpty()) {
                        breakBefore = NO_BREAK;
                    } else if (firstSentenceInLine) {
                        breakBefore = firstLineInParagraph ? PARAGRAPH_BREAK : LINE_BREAK;
                    } else if (endsWithAsciiSentencePunctuation(previousSentence)) {
                        breakBefore = SPACE_BREAK;
                    } else {
                        breakBefore = NO_BREAK;
                    }
                    units.add(new TextUnit(sentence, breakBefore));
                    firstSentenceInLine = false;
                    previousSentence = sentence;
                }
                firstLineInParagraph = false;
            }
        }
        return List.copyOf(units);
    }

    public static List<String> splitSentences(String text) {
        return segment(text).stream().map(TextUnit::text).toList();
    }

    public static String separator(int breakBefore) {
        return switch (breakBefore) {
            case SPACE_BREAK -> " ";
            case LINE_BREAK -> "\n";
            case PARAGRAPH_BREAK -> "\n\n";
            default -> "";
        };
    }

    private static boolean endsWithAsciiSentencePunctuation(String sentence) {
        if (sentence == null || sentence.isEmpty()) {
            return false;
        }
        char last = sentence.charAt(sentence.length() - 1);
        return last == '.' || last == '!' || last == '?' || last == ';';
    }

    /**
     * breakBefore 取值为 NO_BREAK、SPACE_BREAK、LINE_BREAK、PARAGRAPH_BREAK。
     */
    public record TextUnit(String text, int breakBefore) {
    }
}
