package com.documind.conversation;

import java.util.List;

import com.documind.conversation.dto.AskRequest;
import com.documind.conversation.dto.AskResponse;
import com.documind.conversation.dto.ConversationView;
import com.documind.conversation.dto.CreateConversationRequest;
import com.documind.conversation.dto.MessageView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversationService;
    private final ChatService chatService;

    public ConversationController(ConversationService conversationService, ChatService chatService) {
        this.conversationService = conversationService;
        this.chatService = chatService;
    }

    @PostMapping
    public ResponseEntity<ConversationView> create(
            @RequestBody(required = false) @Valid CreateConversationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(conversationService.create(request));
    }

    @GetMapping
    public List<ConversationView> list() {
        return conversationService.list();
    }

    @GetMapping("/{id}/messages")
    public List<MessageView> messages(@PathVariable Long id) {
        return conversationService.messages(id);
    }

    @PostMapping("/{id}/messages")
    public AskResponse ask(@PathVariable Long id, @Valid @RequestBody AskRequest request) {
        return chatService.ask(id, request);
    }
}
