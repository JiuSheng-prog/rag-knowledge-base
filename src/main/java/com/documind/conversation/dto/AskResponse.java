package com.documind.conversation.dto;

import java.util.List;

import com.documind.conversation.AnswerMode;
import com.documind.retrieval.RetrievedItem;

public record AskResponse(
        Long conversationId,
        Long messageId,
        String answer,
        List<RetrievedItem> citations,
        List<RetrievedItem> retrieved,
        AnswerMode answerMode,
        String warning) {
}
