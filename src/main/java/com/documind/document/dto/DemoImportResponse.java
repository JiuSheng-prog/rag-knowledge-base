package com.documind.document.dto;

import java.util.List;

public record DemoImportResponse(
        int importedCount,
        int skippedCount,
        List<DocumentSummary> documents) {
}
