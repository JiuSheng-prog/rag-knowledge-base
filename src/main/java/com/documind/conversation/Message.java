package com.documind.conversation;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "chat_messages", indexes = {
        @Index(name = "idx_messages_conversation", columnList = "conversation_id")
})
public class Message {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MessageRole role;

    @Lob
    @Column(nullable = false)
    private String content;

    @Lob
    @Column(name = "citations_json")
    private String citationsJson;

    @Lob
    @Column(name = "retrieved_json")
    private String retrievedJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer_mode", length = 32)
    private AnswerMode answerMode;

    @Column(name = "warning", length = 1000)
    private String warning;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Message() {
    }

    private Message(
            Conversation conversation,
            MessageRole role,
            String content,
            String citationsJson,
            String retrievedJson,
            AnswerMode answerMode,
            String warning) {
        this.conversation = conversation;
        this.role = role;
        this.content = content;
        this.citationsJson = citationsJson;
        this.retrievedJson = retrievedJson;
        this.answerMode = answerMode;
        this.warning = warning;
    }

    public static Message user(Conversation conversation, String content) {
        return new Message(conversation, MessageRole.USER, content, null, null, null, null);
    }

    public static Message assistant(
            Conversation conversation,
            String content,
            String citationsJson,
            String retrievedJson,
            AnswerMode answerMode,
            String warning) {
        return new Message(
                conversation,
                MessageRole.ASSISTANT,
                content,
                citationsJson,
                retrievedJson,
                answerMode,
                warning);
    }

    @PrePersist
    void initializeCreatedAt() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Conversation getConversation() {
        return conversation;
    }

    public MessageRole getRole() {
        return role;
    }

    public String getContent() {
        return content;
    }

    public String getCitationsJson() {
        return citationsJson;
    }

    public String getRetrievedJson() {
        return retrievedJson;
    }

    public AnswerMode getAnswerMode() {
        return answerMode;
    }

    public String getWarning() {
        return warning;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
