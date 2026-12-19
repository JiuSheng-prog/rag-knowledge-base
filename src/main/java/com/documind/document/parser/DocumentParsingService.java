package com.documind.document.parser;

import java.util.List;
import java.util.Locale;

import com.documind.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 根据文件名选择提取器，并给出稳定的 MIME 类型。
 */
@Service
public class DocumentParsingService {

    private final List<FileTextExtractor> extractors;

    public DocumentParsingService(List<FileTextExtractor> extractors) {
        this.extractors = List.copyOf(extractors);
    }

    public boolean supports(String fileName) {
        return mimeType(fileName) != null;
    }

    public String mimeType(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".txt")) {
            return "text/plain";
        }
        if (lower.endsWith(".md")) {
            return "text/markdown";
        }
        if (lower.endsWith(".pdf")) {
            return "application/pdf";
        }
        return null;
    }

    public ExtractedDocument parse(String fileName, byte[] content) {
        return extractors.stream()
                .filter(extractor -> extractor.supports(fileName))
                .findFirst()
                .orElseThrow(() -> new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "UNSUPPORTED_FILE_TYPE",
                        "仅支持 .txt、.md、.pdf 文件"))
                .extract(content);
    }
}
