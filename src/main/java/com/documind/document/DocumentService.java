package com.documind.document;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import com.documind.common.ApiException;
import com.documind.document.chunking.ChineseTextChunker;
import com.documind.document.dto.ChunkView;
import com.documind.document.dto.DemoImportResponse;
import com.documind.document.dto.DocumentDetail;
import com.documind.document.dto.DocumentSummary;
import com.documind.document.parser.DocumentParsingService;
import com.documind.document.parser.ExtractedDocument;
import com.documind.document.parser.ExtractedPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    public static final long MAX_FILE_SIZE = 10L * 1024 * 1024;

    private static final List<DemoResource> DEMO_RESOURCES = List.of(
            new DemoResource("attendance-policy", "demo/attendance-policy.md", "员工考勤与休假管理制度.md"),
            new DemoResource("expense-policy", "demo/expense-policy.md", "费用报销管理制度.md"),
            new DemoResource("information-security-policy", "demo/information-security-policy.md", "信息安全管理制度.md"));

    private final DocumentRepository documentRepository;
    private final DocumentChunkRepository chunkRepository;
    private final DocumentParsingService parsingService;
    private final ChineseTextChunker chunker;
    private final ApplicationEventPublisher eventPublisher;

    public DocumentService(
            DocumentRepository documentRepository,
            DocumentChunkRepository chunkRepository,
            DocumentParsingService parsingService,
            ChineseTextChunker chunker,
            ApplicationEventPublisher eventPublisher) {
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.parsingService = parsingService;
        this.chunker = chunker;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public DocumentSummary upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "请选择要上传的文件");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "单个文件不能超过 10MB");
        }
        String fileName = sanitizeFileName(file.getOriginalFilename());
        if (!parsingService.supports(fileName)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_FILE_TYPE", "仅支持 .txt、.md、.pdf 文件");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_READ_FAILED", "读取上传文件失败，请重试");
        }
        if (content.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "上传的文件内容为空");
        }
        DocumentSummary summary = storeDocument(
                fileName, content, DocumentSource.UPLOAD, null, parsingService.mimeType(fileName));
        log.info("文档上传成功：id={}, name={}, chunks={}", summary.id(), summary.name(), summary.chunkCount());
        return summary;
    }

    @Transactional(readOnly = true)
    public List<DocumentSummary> list() {
        return documentRepository.findAllByOrderByCreatedAtDescIdDesc().stream()
                .map(DocumentService::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public DocumentDetail get(Long id) {
        Document document = findDocument(id);
        List<ChunkView> chunks = chunkRepository.findByDocumentIdOrderByChunkIndexAsc(id).stream()
                .map(chunk -> new ChunkView(
                        chunk.getId(), chunk.getChunkIndex(), chunk.getPageNumber(), chunk.getContent()))
                .toList();
        return new DocumentDetail(
                document.getId(),
                document.getName(),
                document.getContentType(),
                document.getFileSize(),
                document.getPageCount(),
                document.getChunkCount(),
                document.getSource(),
                document.getCreatedAt(),
                chunks);
    }

    @Transactional
    public void delete(Long id) {
        Document document = findDocument(id);
        documentRepository.delete(document);
        eventPublisher.publishEvent(new DocumentChangedEvent());
        log.info("文档已删除：id={}, name={}", id, document.getName());
    }

    @Transactional
    public DemoImportResponse importDemoDocuments() {
        int imported = 0;
        int skipped = 0;
        List<DocumentSummary> importedDocuments = new ArrayList<>();
        for (DemoResource resource : DEMO_RESOURCES) {
            if (documentRepository.existsByDemoKey(resource.demoKey())) {
                skipped++;
                continue;
            }
            byte[] content = readDemoResource(resource.resourcePath());
            DocumentSummary summary = storeDocument(
                    resource.displayName(),
                    content,
                    DocumentSource.DEMO,
                    resource.demoKey(),
                    parsingService.mimeType(resource.displayName()));
            imported++;
            importedDocuments.add(summary);
        }
        if (imported > 0) {
            log.info("示例文档导入完成：imported={}, skipped={}", imported, skipped);
        }
        return new DemoImportResponse(imported, skipped, List.copyOf(importedDocuments));
    }

    private DocumentSummary storeDocument(
            String name,
            byte[] content,
            DocumentSource source,
            String demoKey,
            String contentType) {
        ExtractedDocument extracted = parsingService.parse(name, content);
        List<DocumentChunk> chunks = new ArrayList<>();
        int chunkIndex = 1;
        for (ExtractedPage page : extracted.pages()) {
            for (String chunkText : chunker.chunk(page.text())) {
                chunks.add(new DocumentChunk(chunkIndex++, page.pageNumber(), chunkText));
            }
        }
        if (chunks.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY, "EMPTY_DOCUMENT", "未能从文档中切分出有效内容");
        }

        Document document = new Document(
                name, contentType, content.length, extracted.pageCount(), chunks.size(), source, demoKey);
        chunks.forEach(document::addChunk);
        Document saved = documentRepository.save(document);
        eventPublisher.publishEvent(new DocumentChangedEvent());
        return toSummary(saved);
    }

    private Document findDocument(Long id) {
        return documentRepository.findById(id)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "文档不存在或已被删除"));
    }

    private static DocumentSummary toSummary(Document document) {
        return new DocumentSummary(
                document.getId(),
                document.getName(),
                document.getContentType(),
                document.getFileSize(),
                document.getPageCount(),
                document.getChunkCount(),
                document.getSource(),
                document.getCreatedAt());
    }

    private static byte[] readDemoResource(String path) {
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "DEMO_RESOURCE_MISSING", "内置示例文档缺失：" + path);
        }
        try (InputStream inputStream = resource.getInputStream()) {
            return inputStream.readAllBytes();
        } catch (IOException exception) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "DEMO_RESOURCE_MISSING", "读取内置示例文档失败：" + path);
        }
    }

    private static String sanitizeFileName(String originalFileName) {
        if (originalFileName == null || originalFileName.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE_NAME", "文件名不能为空");
        }
        String normalized = originalFileName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        if (lastSlash >= 0) {
            normalized = normalized.substring(lastSlash + 1);
        }
        normalized = normalized.replaceAll("[\\p{Cntrl}]", "").strip();
        if (normalized.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE_NAME", "文件名不能为空");
        }
        if (normalized.length() > 255) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE_NAME", "文件名不能超过 255 个字符");
        }
        return normalized;
    }

    private record DemoResource(String demoKey, String resourcePath, String displayName) {
    }
}
