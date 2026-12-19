package com.documind.conversation.answer;

/**
 * LLM 调用失败（网络、HTTP 状态、返回内容异常等）。上层会据此降级到离线回答器。
 */
public class LlmClientException extends RuntimeException {

    public LlmClientException(String message) {
        super(message);
    }
}
