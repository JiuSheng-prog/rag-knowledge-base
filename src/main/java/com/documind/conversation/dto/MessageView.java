package com.documind.conversation.dto;

import java.time.Instant;
import java.util.List;

import com.documind.conversation.AnswerMode;
import com.documind.conversation.MessageRole;
import com.documind.retrieval.RetrievedItem;

public record MessageView(
        Long id,
        MessageRole role,
        String content,
        List<RetrievedItem> citations,
        List<RetrievedItem> retrieved,
        AnswerMode answerMode,
        String warning,
        Instant createdAt) {
}
