package com.documind.api;

import java.util.Map;

import com.documind.conversation.answer.CitationSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConversationApiIntegrationTest extends AbstractApiIntegrationTest {

    @Test
    void askReturnsOfflineAnswerWithCitationsAndPersistsHistory() throws Exception {
        importDemoDocuments();
        JsonNode conversation = createConversation();
        long conversationId = conversation.get("id").asLong();
        assertThat(conversation.get("title").asText()).isEqualTo("新会话");
        assertThat(conversation.get("messageCount").asLong()).isZero();

        MvcResult askResult = ask(conversationId, "年假有多少天？");
        assertThat(askResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode response = json(askResult);

        assertThat(response.get("answerMode").asText()).isEqualTo("OFFLINE");
        assertThat(response.get("warning").isNull()).isTrue();
        String answer = response.get("answer").asText();
        assertThat(answer).contains("年假", "年假为5天", "年假为10天", "年假为15天");
        assertThat(answer).doesNotContain("##");
        CitationSupport.CitationInspection inspection =
                CitationSupport.inspect(answer, response.get("retrieved").size());
        assertThat(inspection.hasInvalidReference()).isFalse();
        assertThat(inspection.citedNumbers()).isNotEmpty();
        assertThat(response.get("citations").size()).isEqualTo(inspection.citedNumbers().size());
        assertThat(response.get("citations").size()).isGreaterThan(0);
        assertThat(response.get("retrieved").size()).isGreaterThan(0);
        assertThat(response.get("citations").get(0).get("documentName").asText()).contains("考勤");
        assertThat(response.get("messageId").isNumber()).isTrue();

        JsonNode retrieved = response.get("retrieved");
        for (int i = 0; i < retrieved.size(); i++) {
            JsonNode item = retrieved.get(i);
            assertThat(item.get("citationNo").asInt()).isEqualTo(i + 1);
            assertThat(item.get("documentName").asText()).isNotBlank();
            assertThat(item.get("snippet").asText()).isNotBlank();
            assertThat(item.get("score").asDouble()).isGreaterThan(0.0);
            assertThat(item.get("chunkIndex").asInt()).isGreaterThan(0);
            assertThat(item.get("page").isNull() || item.get("page").isInt()).isTrue();
        }

        MvcResult listResult = mockMvc.perform(get("/api/conversations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].messageCount").value(2))
                .andReturn();
        JsonNode conversations = json(listResult);
        assertThat(conversations.get(0).get("id").asLong()).isEqualTo(conversationId);
        assertThat(conversations.get(0).get("title").asText()).contains("年假");

        MvcResult historyResult = mockMvc.perform(get("/api/conversations/{id}/messages", conversationId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode messages = json(historyResult);
        assertThat(messages.size()).isEqualTo(2);
        assertThat(messages.get(0).get("role").asText()).isEqualTo("USER");
        assertThat(messages.get(0).get("content").asText()).isEqualTo("年假有多少天？");
        assertThat(messages.get(1).get("role").asText()).isEqualTo("ASSISTANT");
        assertThat(messages.get(1).get("content").asText()).isEqualTo(answer);
        assertThat(messages.get(1).get("answerMode").asText()).isEqualTo("OFFLINE");
        assertThat(messages.get(1).get("citations").size())
                .isEqualTo(response.get("citations").size());
        assertThat(messages.get(1).get("retrieved").size())
                .isEqualTo(response.get("retrieved").size());
        assertThat(messageRepository.count()).isEqualTo(2);
    }

    @Test
    void invalidQuestionReturnsUnifiedValidationErrorAndStoresNothing() throws Exception {
        long conversationId = createConversation().get("id").asLong();

        mockMvc.perform(post("/api/conversations/{id}/messages", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("question", "   "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.path").value("/api/conversations/" + conversationId + "/messages"))
                .andExpect(jsonPath("$.fieldErrors.question").value("问题不能为空"))
                .andExpect(jsonPath("$.fieldErrors").isMap());

        mockMvc.perform(post("/api/conversations/{id}/messages", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                Map.of("question", "年假有多少天？", "topK", 11))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.topK").value("topK 不能大于 10"));

        assertThat(messageRepository.count()).isZero();
    }

    @Test
    void unknownConversationReturnsNotFoundError() throws Exception {
        mockMvc.perform(post("/api/conversations/{id}/messages", 999_999L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("question", "年假有多少天？"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/conversations/999999/messages"))
                .andExpect(jsonPath("$.fieldErrors").isMap());
    }
}
