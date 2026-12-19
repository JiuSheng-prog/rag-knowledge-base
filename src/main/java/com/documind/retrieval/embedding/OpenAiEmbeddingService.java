package com.documind.retrieval.embedding;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.documind.common.ApiException;
import com.documind.config.EmbeddingProperties;
import com.documind.config.LlmProperties;
import com.documind.config.OpenAiRestClientFactory;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * 可选的 OpenAI 兼容 /embeddings 实现。未配置完整时不会创建该 Bean，离线模式不受影响。
 */
public final class OpenAiEmbeddingService implements EmbeddingService {

    private static final int BATCH_SIZE = 32;

    private final RestClient restClient;
    private final String apiKey;
    private final String model;

    public OpenAiEmbeddingService(
            RestClient.Builder restClientBuilder,
            LlmProperties llmProperties,
            EmbeddingProperties embeddingProperties) {
        if (!llmProperties.isConfigured()) {
            throw new IllegalStateException(
                    "app.embedding.provider=openai 需要配置 LLM_API_KEY、LLM_BASE_URL 和 LLM_MODEL");
        }
        if (embeddingProperties.model().isBlank()) {
            throw new IllegalStateException("app.embedding.provider=openai 需要配置 LLM_EMBEDDING_MODEL");
        }
        this.restClient = OpenAiRestClientFactory.create(restClientBuilder, llmProperties);
        this.apiKey = llmProperties.apiKey();
        this.model = embeddingProperties.model();
    }

    @Override
    public String providerName() {
        return "openai";
    }

    @Override
    public float[] embed(String text) {
        return embedAll(List.of(text)).get(0);
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        if (texts.isEmpty()) {
            return List.of();
        }
        List<float[]> result = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += BATCH_SIZE) {
            List<String> batch = texts.subList(start, Math.min(texts.size(), start + BATCH_SIZE));
            result.addAll(requestBatch(batch));
        }
        return result;
    }

    private List<float[]> requestBatch(List<String> batch) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", batch);
        try {
            JsonNode response = restClient.post()
                    .uri("/embeddings")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            return parseEmbeddings(response, batch.size());
        } catch (RestClientResponseException exception) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "EMBEDDING_SERVICE_ERROR",
                    "向量服务调用失败（HTTP " + exception.getStatusCode().value() + "）");
        } catch (RestClientException exception) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "EMBEDDING_SERVICE_ERROR",
                    "向量服务调用失败，请检查网络或 LLM_BASE_URL 配置");
        }
    }

    private List<float[]> parseEmbeddings(JsonNode response, int expectedSize) {
        JsonNode data = response == null ? null : response.path("data");
        if (data == null || !data.isArray() || data.size() != expectedSize) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "EMBEDDING_SERVICE_ERROR", "向量服务返回的数据不完整");
        }
        float[][] ordered = new float[expectedSize][];
        for (int position = 0; position < data.size(); position++) {
            JsonNode item = data.get(position);
            int index = item.path("index").asInt(position);
            if (index < 0 || index >= expectedSize) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "EMBEDDING_SERVICE_ERROR", "向量服务返回的索引不合法");
            }
            JsonNode embedding = item.path("embedding");
            if (!embedding.isArray() || embedding.isEmpty()) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "EMBEDDING_SERVICE_ERROR", "向量服务返回了空向量");
            }
            float[] vector = new float[embedding.size()];
            for (int i = 0; i < embedding.size(); i++) {
                vector[i] = (float) embedding.get(i).asDouble();
            }
            ordered[index] = vector;
        }
        return Arrays.asList(ordered);
    }
}
