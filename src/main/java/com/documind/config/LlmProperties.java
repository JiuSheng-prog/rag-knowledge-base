package com.documind.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * OpenAI 兼容接口配置。apiKey 与 model 同时非空时才会启用 LLM。
 */
@ConfigurationProperties(prefix = "app.llm")
public record LlmProperties(String apiKey, String baseUrl, String model, int timeoutSeconds) {

    public LlmProperties {
        apiKey = apiKey == null ? "" : apiKey.trim();
        baseUrl = (baseUrl == null || baseUrl.isBlank())
                ? "https://api.openai.com/v1"
                : baseUrl.trim();
        model = model == null ? "" : model.trim();
        if (timeoutSeconds <= 0) {
            timeoutSeconds = 30;
        }
    }

    public boolean isConfigured() {
        return !apiKey.isBlank() && !model.isBlank() && !baseUrl.isBlank();
    }

    public String normalizedBaseUrl() {
        String value = baseUrl;
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
