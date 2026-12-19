package com.documind.document.parser;

import java.util.List;

/**
 * 解析结果。pageCount 仅对分页文档（PDF）有值；pages 中只有包含文本的页面。
 */
public record ExtractedDocument(Integer pageCount, List<ExtractedPage> pages) {

    public ExtractedDocument {
        pages = List.copyOf(pages);
    }
}
