package com.documind.conversation;

import java.util.List;

import com.documind.common.ApiException;
import com.documind.conversation.dto.ConversationView;
import com.documind.conversation.dto.CreateConversationRequest;
import com.documind.conversation.dto.MessageView;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final MessageViewMapper messageViewMapper;

    public ConversationService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            MessageViewMapper messageViewMapper) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.messageViewMapper = messageViewMapper;
    }

    @Transactional
    public ConversationView create(CreateConversationRequest request) {
        String title = request == null || request.title() == null || request.title().isBlank()
                ? Conversation.DEFAULT_TITLE
                : request.title().strip();
        if (title.length() > 80) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "会话标题不能超过 80 个字符");
        }
        Conversation conversation = conversationRepository.save(new Conversation(title));
        return toView(conversation, 0);
    }

    @Transactional(readOnly = true)
    public List<ConversationView> list() {
        return conversationRepository.findAllByOrderByUpdatedAtDescIdDesc().stream()
                .map(conversation -> toView(
                        conversation, messageRepository.countByConversationId(conversation.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MessageView> messages(Long conversationId) {
        findConversation(conversationId);
        return messageRepository.findByConversationIdOrderByIdAsc(conversationId).stream()
                .map(messageViewMapper::toView)
                .toList();
    }

    private Conversation findConversation(Long conversationId) {
        return conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "会话不存在或已被删除"));
    }

    private static ConversationView toView(Conversation conversation, long messageCount) {
        return new ConversationView(
                conversation.getId(),
                conversation.getTitle(),
                messageCount,
                conversation.getCreatedAt(),
                conversation.getUpdatedAt());
    }
}
