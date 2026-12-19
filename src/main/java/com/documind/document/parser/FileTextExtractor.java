package com.documind.document.parser;

/**
 * 某一种文件格式的文本提取器。
 */
public interface FileTextExtractor {

    boolean supports(String fileName);

    ExtractedDocument extract(byte[] content);
}
