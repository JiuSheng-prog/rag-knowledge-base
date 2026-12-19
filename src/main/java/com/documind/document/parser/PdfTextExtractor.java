package com.documind.document.parser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.documind.common.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 基于 PDFBox 3 的 PDF 文本提取，逐页保留 1 起始的页码。
 */
@Component
public class PdfTextExtractor implements FileTextExtractor {

    /** 单文件页数上限，防止异常大文件耗尽解析资源。 */
    static final int MAX_PAGES = 200;

    @Override
    public boolean supports(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    @Override
    public ExtractedDocument extract(byte[] content) {
        try (PDDocument document = Loader.loadPDF(content)) {
            int pageCount = document.getNumberOfPages();
            if (pageCount == 0) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "EMPTY_DOCUMENT", "PDF 不包含任何页面");
            }
            if (pageCount > MAX_PAGES) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "PDF_TOO_MANY_PAGES",
                        "PDF 页数超过 " + MAX_PAGES + " 页上限，请拆分后上传");
            }

            List<ExtractedPage> pages = new ArrayList<>();
            for (int pageNumber = 1; pageNumber <= pageCount; pageNumber++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(true);
                stripper.setStartPage(pageNumber);
                stripper.setEndPage(pageNumber);
                String text = stripper.getText(document);
                if (text != null && !text.isBlank()) {
                    pages.add(new ExtractedPage(pageNumber, text));
                }
            }
            if (pages.isEmpty()) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "EMPTY_DOCUMENT",
                        "未能从 PDF 中提取到文本，暂不支持扫描件（OCR）");
            }
            return new ExtractedDocument(pageCount, pages);
        } catch (InvalidPasswordException exception) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "ENCRYPTED_PDF",
                    "暂不支持加密的 PDF 文件，请解除密码保护后重试");
        } catch (IOException exception) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "PDF_PARSE_FAILED",
                    "PDF 解析失败，请确认文件完整且未损坏");
        }
    }
}
