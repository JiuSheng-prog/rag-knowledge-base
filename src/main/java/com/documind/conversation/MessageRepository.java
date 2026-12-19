package com.documind.conversation;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MessageRepository extends JpaRepository<Message, Long> {

    List<Message> findByConversationIdOrderByIdAsc(Long conversationId);

    long countByConversationId(Long conversationId);

    Page<Message> findByConversationIdOrderByIdDesc(Long conversationId, Pageable pageable);
}
