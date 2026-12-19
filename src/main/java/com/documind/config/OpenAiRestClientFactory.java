package com.documind.config;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 为 OpenAI 兼容接口创建带超时的 RestClient。连接超时最多 10 秒，读取超时由配置决定。
 */
public final class OpenAiRestClientFactory {

    private static final int MAX_CONNECT_TIMEOUT_MILLIS = 10_000;

    private OpenAiRestClientFactory() {
    }

    public static RestClient create(RestClient.Builder builder, LlmProperties llm) {
        int readTimeoutMillis = llm.timeoutSeconds() * 1000;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Math.min(MAX_CONNECT_TIMEOUT_MILLIS, readTimeoutMillis));
        requestFactory.setReadTimeout(readTimeoutMillis);
        return builder
                .requestFactory(requestFactory)
                .baseUrl(llm.normalizedBaseUrl())
                .build();
    }
}
