package com.documind.conversation.answer;

/**
 * 发给 OpenAI 兼容 /chat/completions 的一条对话消息，role 取值为 system / user / assistant。
 */
public record ChatTurn(String role, String content) {
}
