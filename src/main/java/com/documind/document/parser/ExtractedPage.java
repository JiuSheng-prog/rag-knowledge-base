package com.documind.document.parser;

/**
 * 提取出的一页文本。pageNumber 为 null 表示来源不是分页文档（如 .txt/.md）。
 */
public record ExtractedPage(Integer pageNumber, String text) {
}
