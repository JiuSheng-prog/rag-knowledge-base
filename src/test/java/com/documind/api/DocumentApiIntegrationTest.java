package com.documind.api;

import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.documind.retrieval.RetrievedItem;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DocumentApiIntegrationTest extends AbstractApiIntegrationTest {

    @Test
    void uploadListsReadsDetailAndCascadeDeletesDocument() throws Exception {
        String fileName = "差旅与考勤制度.txt";
        MockMultipartFile file = new MockMultipartFile(
                "file", fileName, "text/plain", utf8(samplePolicy()));

        MvcResult uploadResult = mockMvc.perform(multipart("/api/documents").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(fileName))
                .andExpect(jsonPath("$.source").value("UPLOAD"))
                .andExpect(jsonPath("$.contentType").value("text/plain"))
                .andExpect(jsonPath("$.chunkCount", greaterThan(1)))
                .andReturn();
        JsonNode uploaded = json(uploadResult);
        long documentId = uploaded.get("id").asLong();
        int chunkCount = uploaded.get("chunkCount").asInt();
        assertThat(documentChunkRepository.countByDocumentId(documentId)).isEqualTo(chunkCount);

        mockMvc.perform(get("/api/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value(fileName));

        MvcResult detailResult = mockMvc.perform(get("/api/documents/{id}", documentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chunks", hasSize(chunkCount)))
                .andReturn();
        JsonNode chunks = json(detailResult).get("chunks");
        for (JsonNode chunk : chunks) {
            assertThat(chunk.get("content").asText()).isNotBlank();
            assertThat(chunk.get("page").isNull()).isTrue();
            assertThat(chunk.get("chunkIndex").asInt()).isGreaterThan(0);
        }

        mockMvc.perform(delete("/api/documents/{id}", documentId))
                .andExpect(status().isNoContent());
        assertThat(documentRepository.existsById(documentId)).isFalse();
        assertThat(documentChunkRepository.countByDocumentId(documentId)).isZero();

        mockMvc.perform(get("/api/documents/{id}", documentId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("DOCUMENT_NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/documents/" + documentId))
                .andExpect(jsonPath("$.fieldErrors").isMap());
    }

    @Test
    void pdfUploadKeepsOneBasedPageNumbers() throws Exception {
        byte[] pdf = createTwoPagePdf();
        MvcResult uploadResult = mockMvc.perform(multipart("/api/documents")
                        .file(new MockMultipartFile("file", "handbook.pdf", "application/pdf", pdf)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("application/pdf"))
                .andExpect(jsonPath("$.pageCount").value(2))
                .andReturn();
        long documentId = json(uploadResult).get("id").asLong();

        MvcResult detailResult = mockMvc.perform(get("/api/documents/{id}", documentId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode chunks = json(detailResult).get("chunks");
        assertThat(chunks.size()).isGreaterThanOrEqualTo(2);
        Set<Integer> pages = new HashSet<>();
        for (JsonNode chunk : chunks) {
            assertThat(chunk.get("page").isInt()).isTrue();
            pages.add(chunk.get("page").asInt());
        }
        assertThat(pages).contains(1, 2);
    }

    @Test
    void rejectsUnsupportedFileTypeWithUnifiedError() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "notes.docx", "application/octet-stream", utf8("not supported"));

        mockMvc.perform(multipart("/api/documents").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_FILE_TYPE"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.path").value("/api/documents"))
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.fieldErrors").isMap());

        mockMvc.perform(get("/api/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void demoImportIsIdempotentAndStoresChunks() throws Exception {
        MvcResult first = mockMvc.perform(post("/api/documents/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(3))
                .andExpect(jsonPath("$.skippedCount").value(0))
                .andExpect(jsonPath("$.documents", hasSize(3)))
                .andReturn();
        assertThat(json(first).get("documents").get(0).get("source").asText()).isEqualTo("DEMO");

        mockMvc.perform(post("/api/documents/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(0))
                .andExpect(jsonPath("$.skippedCount").value(3))
                .andExpect(jsonPath("$.documents", hasSize(0)));

        mockMvc.perform(get("/api/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));
        assertThat(documentChunkRepository.count()).isGreaterThan(0);
    }

    @Test
    void retrievalIndexIsInvalidatedAfterUploadAndDelete() throws Exception {
        String content = "星尘计划访客门禁申请由行政部统一办理。申请人应提前一个工作日提交访客名单，"
                + "并在前台领取临时门禁卡。";
        MvcResult uploadResult = mockMvc.perform(multipart("/api/documents")
                        .file(new MockMultipartFile("file", "访客门禁说明.txt", "text/plain", utf8(content))))
                .andExpect(status().isCreated())
                .andReturn();
        long documentId = json(uploadResult).get("id").asLong();

        List<RetrievedItem> beforeDelete = retrievalService.retrieve("星尘计划访客门禁如何申请", 5);
        assertThat(beforeDelete).isNotEmpty();
        assertThat(beforeDelete).extracting(RetrievedItem::documentId).contains(documentId);

        mockMvc.perform(delete("/api/documents/{id}", documentId))
                .andExpect(status().isNoContent());

        List<RetrievedItem> afterDelete = retrievalService.retrieve("星尘计划访客门禁如何申请", 5);
        assertThat(afterDelete).noneMatch(item -> item.documentId() == documentId);
        assertThat(afterDelete).isEmpty();
    }

    private static String samplePolicy() {
        StringBuilder text = new StringBuilder("星尘公司考勤与休假管理办法（测试文档）\n\n");
        for (int i = 1; i <= 20; i++) {
            text.append("第").append(i)
                    .append("条 员工因公外出应提前在系统提交申请，经直属主管批准后方可执行；"
                            + "未经批准的外出按事假处理。员工应保存审批记录，并在返回后三个工作日内归档。\n");
        }
        return text.toString();
    }

    private static byte[] createTwoPagePdf() throws Exception {
        try (PDDocument document = new PDDocument()) {
            addPdfPage(document, "Travel policy page one: airfare must be economy class.");
            addPdfPage(document, "Expense policy page two: claims are due within thirty days.");
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            document.save(outputStream);
            return outputStream.toByteArray();
        }
    }

    private static void addPdfPage(PDDocument document, String text) throws Exception {
        PDPage page = new PDPage();
        document.addPage(page);
        try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
            contentStream.beginText();
            contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            contentStream.newLineAtOffset(50, 700);
            contentStream.showText(text);
            contentStream.endText();
        }
    }
}
