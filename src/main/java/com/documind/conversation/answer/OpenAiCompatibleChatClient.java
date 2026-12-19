package com.documind.conversation.answer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.documind.config.LlmProperties;
import com.documind.config.OpenAiRestClientFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * 通过 Spring RestClient 调用 OpenAI 兼容 /chat/completions 接口，不依赖 Spring AI / LangChain4j。
 */
@Component
public class OpenAiCompatibleChatClient implements ChatCompletionClient {

    private final LlmProperties llmProperties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public OpenAiCompatibleChatClient(
            RestClient.Builder restClientBuilder,
            LlmProperties llmProperties,
            ObjectMapper objectMapper) {
        this.llmProperties = llmProperties;
        this.restClient = OpenAiRestClientFactory.create(restClientBuilder, llmProperties);
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean isConfigured() {
        return llmProperties.isConfigured();
    }

    @Override
    public String complete(List<ChatTurn> messages) {
        if (!isConfigured()) {
            throw new LlmClientException("LLM 尚未配置");
        }
        if (messages == null || messages.isEmpty()) {
            throw new LlmClientException("对话消息为空");
        }

        List<Map<String, String>> wireMessages = new ArrayList<>(messages.size());
        for (ChatTurn message : messages) {
            Map<String, String> wireMessage = new LinkedHashMap<>();
            wireMessage.put("role", message.role());
            wireMessage.put("content", message.content());
            wireMessages.add(wireMessage);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", llmProperties.model());
        body.put("messages", wireMessages);
        body.put("stream", false);

        JsonNode response;
        try {
            response = restClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + llmProperties.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException exception) {
            String detail = extractErrorMessage(exception.getResponseBodyAsString());
            String message = "LLM 服务返回 HTTP " + exception.getStatusCode().value();
            if (!detail.isBlank()) {
                message += "：" + detail;
            }
            throw new LlmClientException(message);
        } catch (RestClientException exception) {
            throw new LlmClientException("LLM 服务请求失败，请检查网络、LLM_BASE_URL 或服务可用性");
        }

        String content = extractContent(response);
        if (content == null || content.isBlank()) {
            throw new LlmClientException("LLM 返回了空内容");
        }
        return content.strip();
    }

    private static String extractContent(JsonNode response) {
        if (response == null) {
            return "";
        }
        JsonNode contentNode = response.path("choices").path(0).path("message").path("content");
        if (contentNode.isTextual()) {
            return contentNode.asText();
        }
        if (contentNode.isArray()) {
            StringBuilder content = new StringBuilder();
            for (JsonNode part : contentNode) {
                if (part.has("text")) {
                    content.append(part.path("text").asText());
                }
            }
            return content.toString();
        }
        return "";
    }

    private String extractErrorMessage(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String message = root.path("error").path("message").asText("");
            if (message.isBlank()) {
                message = root.path("message").asText("");
            }
            if (!message.isBlank()) {
                return truncate(message, 240);
            }
        } catch (JsonProcessingException ignored) {
            // 非 JSON 错误响应，下面回退为截断后的纯文本。
        }
        return truncate(responseBody.replaceAll("\\s+", " ").strip(), 240);
    }

    private static String truncate(String value, int maxLength) {
        if (value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength) + "…";
    }
}
