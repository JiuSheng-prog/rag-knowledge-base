package com.documind.conversation.answer;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 引用标记的规范化、提取与合法性校验。回答中的 [n] 必须对应检索证据的 citationNo。
 */
public final class CitationSupport {

    private static final Pattern FULL_WIDTH_CITATION = Pattern.compile("[【［]\\s*(\\d{1,3})\\s*[】］]");
    private static final Pattern ASCII_CITATION = Pattern.compile("\\[(\\d{1,3})]");

    private CitationSupport() {
    }

    /**
     * 将模型偶尔输出的【1】、［1］统一成 [1]，保证前端与接口引用格式一致。
     */
    public static String normalize(String answer) {
        if (answer == null) {
            return "";
        }
        return FULL_WIDTH_CITATION.matcher(answer).replaceAll("[$1]");
    }

    public static CitationInspection inspect(String answer, int evidenceCount) {
        Set<Integer> citedNumbers = new LinkedHashSet<>();
        boolean invalid = false;
        if (answer != null) {
            Matcher matcher = ASCII_CITATION.matcher(answer);
            while (matcher.find()) {
                int number = Integer.parseInt(matcher.group(1));
                if (number < 1 || number > evidenceCount) {
                    invalid = true;
                } else {
                    citedNumbers.add(number);
                }
            }
        }
        return new CitationInspection(Collections.unmodifiableSet(citedNumbers), invalid);
    }

    public record CitationInspection(Set<Integer> citedNumbers, boolean hasInvalidReference) {
    }
}
