package com.documind.conversation.answer;

import java.util.List;

/**
 * 对话模型调用抽象，便于替换为其他 OpenAI 兼容服务或在测试中替身。
 */
public interface ChatCompletionClient {

    boolean isConfigured();

    /**
     * @return 模型返回的文本内容；调用失败时抛出 LlmClientException
     */
    String complete(List<ChatTurn> messages);
}
