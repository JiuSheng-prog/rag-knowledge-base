package com.documind.api;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.documind.conversation.ConversationRepository;
import com.documind.conversation.MessageRepository;
import com.documind.document.DocumentChunkRepository;
import com.documind.document.DocumentRepository;
import com.documind.retrieval.KnowledgeRetrievalService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API 集成测试基类。强制关闭 LLM、使用离线 Hash 向量与内存 H2，保证测试不访问网络。
 */
@SpringBootTest(properties = {
        "app.llm.api-key=",
        "app.llm.model=",
        "app.embedding.provider=hash"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class AbstractApiIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected DocumentRepository documentRepository;

    @Autowired
    protected DocumentChunkRepository documentChunkRepository;

    @Autowired
    protected ConversationRepository conversationRepository;

    @Autowired
    protected MessageRepository messageRepository;

    @Autowired
    protected KnowledgeRetrievalService retrievalService;

    @BeforeEach
    void resetDatabase() {
        messageRepository.deleteAllInBatch();
        conversationRepository.deleteAllInBatch();
        documentChunkRepository.deleteAllInBatch();
        documentRepository.deleteAllInBatch();
        retrievalService.invalidateIndex();
    }

    protected MvcResult importDemoDocuments() throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/api/documents/demo"))
                .andExpect(status().isOk())
                .andReturn();
    }

    protected JsonNode createConversation() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post("/api/conversations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andReturn();
        return json(result);
    }

    protected MvcResult ask(long conversationId, String question) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/api/conversations/{id}/messages", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("question", question))))
                .andReturn();
    }

    protected JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    protected static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
