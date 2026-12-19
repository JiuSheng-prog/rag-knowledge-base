package com.documind.conversation;

import java.util.List;

import com.documind.conversation.dto.MessageView;
import com.documind.retrieval.RetrievedItem;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 消息实体与 API 视图之间的转换，同时负责引用/检索证据 JSON 的读写。
 */
@Component
public class MessageViewMapper {

    private static final Logger log = LoggerFactory.getLogger(MessageViewMapper.class);
    private static final TypeReference<List<RetrievedItem>> ITEM_LIST_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public MessageViewMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public MessageView toView(Message message) {
        return new MessageView(
                message.getId(),
                message.getRole(),
                message.getContent(),
                readItems(message.getCitationsJson()),
                readItems(message.getRetrievedJson()),
                message.getAnswerMode(),
                message.getWarning(),
                message.getCreatedAt());
    }

    public String writeItems(List<RetrievedItem> items) {
        try {
            return objectMapper.writeValueAsString(items);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("保存引用信息失败", exception);
        }
    }

    private List<RetrievedItem> readItems(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<RetrievedItem> parsed = objectMapper.readValue(json, ITEM_LIST_TYPE);
            return parsed == null ? List.of() : List.copyOf(parsed);
        } catch (JsonProcessingException exception) {
            log.warn("消息中的引用信息解析失败，已忽略：{}", exception.getOriginalMessage());
            return List.of();
        }
    }
}
