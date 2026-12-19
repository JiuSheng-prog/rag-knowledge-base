package com.documind.conversation.dto;

import java.time.Instant;

public record ConversationView(
        Long id,
        String title,
        long messageCount,
        Instant createdAt,
        Instant updatedAt) {
}
