package com.documind.api;

import java.util.List;

import com.documind.conversation.answer.ChatCompletionClient;
import com.documind.conversation.answer.ChatTurn;
import com.documind.conversation.answer.LlmClientException;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用 Mock 替身验证 LLM 成功、历史注入与失败降级，不访问真实模型或网络。
 */
class LlmIntegrationTest extends AbstractApiIntegrationTest {

    @MockBean
    private ChatCompletionClient chatCompletionClient;

    @Test
    @SuppressWarnings("unchecked")
    void validLlmAnswerIsReturnedWithOnlyCitedEvidence() throws Exception {
        when(chatCompletionClient.isConfigured()).thenReturn(true);
        when(chatCompletionClient.complete(anyList()))
                .thenReturn("累计工作满1年不满10年的，年假为5天[1]。");
        importDemoDocuments();
        long conversationId = createConversation().get("id").asLong();

        MvcResult askResult = ask(conversationId, "年假有多少天？");
        assertThat(askResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode response = json(askResult);

        assertThat(response.get("answerMode").asText()).isEqualTo("LLM");
        assertThat(response.get("warning").isNull()).isTrue();
        assertThat(response.get("answer").asText()).isEqualTo("累计工作满1年不满10年的，年假为5天[1]。");
        assertThat(response.get("citations").size()).isEqualTo(1);
        assertThat(response.get("citations").get(0).get("citationNo").asInt()).isEqualTo(1);
        assertThat(response.get("retrieved").size()).isGreaterThan(1);

        ArgumentCaptor<List<ChatTurn>> captor = ArgumentCaptor.forClass(List.class);
        verify(chatCompletionClient).complete(captor.capture());
        List<ChatTurn> prompt = captor.getValue();
        assertThat(prompt).hasSize(2);
        assertThat(prompt.get(0).role()).isEqualTo("system");
        assertThat(prompt.get(prompt.size() - 1).content()).contains("<evidence>", "年假有多少天？");
    }

    @Test
    @SuppressWarnings("unchecked")
    void recentConversationHistoryIsIncludedInTheNextPrompt() throws Exception {
        when(chatCompletionClient.isConfigured()).thenReturn(true);
        when(chatCompletionClient.complete(anyList())).thenReturn("年假为5天[1]。");
        importDemoDocuments();
        long conversationId = createConversation().get("id").asLong();

        assertThat(ask(conversationId, "年假有多少天？").getResponse().getStatus()).isEqualTo(200);
        assertThat(ask(conversationId, "年假满10年有多少天？").getResponse().getStatus()).isEqualTo(200);

        ArgumentCaptor<List<ChatTurn>> captor = ArgumentCaptor.forClass(List.class);
        verify(chatCompletionClient, times(2)).complete(captor.capture());
        List<ChatTurn> secondPrompt = captor.getAllValues().get(1);

        assertThat(secondPrompt).hasSize(4);
        assertThat(secondPrompt.get(0).role()).isEqualTo("system");
        assertThat(secondPrompt.get(1).role()).isEqualTo("user");
        assertThat(secondPrompt.get(1).content()).isEqualTo("年假有多少天？");
        assertThat(secondPrompt.get(2).role()).isEqualTo("assistant");
        assertThat(secondPrompt.get(2).content()).isEqualTo("年假为5天[1]。");
        assertThat(secondPrompt.get(3).role()).isEqualTo("user");
        assertThat(secondPrompt.get(3).content()).contains("年假满10年有多少天？");
    }

    @Test
    void llmFailureFallsBackToOfflineAnswerAndPersistsWarning() throws Exception {
        when(chatCompletionClient.isConfigured()).thenReturn(true);
        when(chatCompletionClient.complete(anyList()))
                .thenThrow(new LlmClientException("上游服务超时（模拟）"));
        importDemoDocuments();
        long conversationId = createConversation().get("id").asLong();

        MvcResult askResult = ask(conversationId, "年假有多少天？");
        assertThat(askResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode response = json(askResult);

        assertThat(response.get("answerMode").asText()).isEqualTo("OFFLINE_FALLBACK");
        assertThat(response.get("warning").asText()).contains("降级", "上游服务超时");
        assertThat(response.get("answer").asText()).contains("年假").containsPattern("\\[\\d+]");
        assertThat(response.get("citations").size()).isGreaterThan(0);
        assertThat(response.get("retrieved").size()).isGreaterThan(0);

        MvcResult historyResult = mockMvc.perform(get("/api/conversations/{id}/messages", conversationId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode messages = json(historyResult);
        assertThat(messages.size()).isEqualTo(2);
        assertThat(messages.get(1).get("answerMode").asText()).isEqualTo("OFFLINE_FALLBACK");
        assertThat(messages.get(1).get("warning").asText()).contains("上游服务超时");
        assertThat(messages.get(1).get("citations").size())
                .isEqualTo(response.get("citations").size());
    }

    @Test
    void llmAnswerWithoutValidCitationFallsBackInsteadOfBeingShownUnverified() throws Exception {
        when(chatCompletionClient.isConfigured()).thenReturn(true);
        when(chatCompletionClient.complete(anyList())).thenReturn("年假为5天。");
        importDemoDocuments();
        long conversationId = createConversation().get("id").asLong();

        MvcResult askResult = ask(conversationId, "年假有多少天？");
        assertThat(askResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode response = json(askResult);

        assertThat(response.get("answerMode").asText()).isEqualTo("OFFLINE_FALLBACK");
        assertThat(response.get("warning").asText()).contains("未包含有效引用");
        assertThat(response.get("answer").asText()).containsPattern("\\[\\d+]");
        assertThat(response.get("answer").asText()).isNotEqualTo("年假为5天。");
        assertThat(response.get("citations").size()).isGreaterThan(0);
    }
}
