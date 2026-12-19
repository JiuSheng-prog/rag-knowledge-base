package com.documind.retrieval;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 面向中文的轻量分词器：中文连续片段取字符二元组（单字片段保留单字），英文与数字取连续词。
 * 不依赖外部词典，保证同一文本在不同机器上的切分结果完全一致。
 */
public final class TextTokenizer {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\\p{IsHan}+|[a-z0-9]+");

    private TextTokenizer() {
    }

    public static List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        Matcher matcher = TOKEN_PATTERN.matcher(normalized);
        List<String> tokens = new ArrayList<>();
        while (matcher.find()) {
            String run = matcher.group();
            if (Character.UnicodeScript.of(run.codePointAt(0)) == Character.UnicodeScript.HAN) {
                int[] codePoints = run.codePoints().toArray();
                if (codePoints.length == 1) {
                    tokens.add(run);
                } else {
                    for (int i = 0; i < codePoints.length - 1; i++) {
                        tokens.add(new String(codePoints, i, 2));
                    }
                }
            } else {
                tokens.add(run);
            }
        }
        return tokens;
    }
}
