package com.documind.conversation;

/**
 * 回答生成方式：离线、LLM、因 LLM 调用失败而降级为离线。
 */
public enum AnswerMode {
    OFFLINE,
    LLM,
    OFFLINE_FALLBACK
}
