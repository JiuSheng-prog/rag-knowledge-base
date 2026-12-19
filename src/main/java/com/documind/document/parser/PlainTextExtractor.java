package com.documind.document.parser;

import java.util.List;
import java.util.Locale;

import com.documind.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * .txt / .md 文本提取。
 */
@Component
public class PlainTextExtractor implements FileTextExtractor {

    @Override
    public boolean supports(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".txt") || lower.endsWith(".md");
    }

    @Override
    public ExtractedDocument extract(byte[] content) {
        String text = TextDecoder.decode(content);
        if (text.isBlank()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "EMPTY_DOCUMENT", "文档不包含可提取的文本");
        }
        return new ExtractedDocument(null, List.of(new ExtractedPage(null, text)));
    }
}
