package com.documind.health;

import java.time.Instant;

import com.documind.config.LlmProperties;
import com.documind.conversation.answer.ChatCompletionClient;
import com.documind.retrieval.embedding.EmbeddingService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final ChatCompletionClient chatCompletionClient;
    private final LlmProperties llmProperties;
    private final EmbeddingService embeddingService;
    private final String version;

    public HealthController(
            ChatCompletionClient chatCompletionClient,
            LlmProperties llmProperties,
            EmbeddingService embeddingService,
            @Value("${info.app.version:1.0.0}") String version) {
        this.chatCompletionClient = chatCompletionClient;
        this.llmProperties = llmProperties;
        this.embeddingService = embeddingService;
        this.version = version;
    }

    @GetMapping("/health")
    public HealthResponse health() {
        boolean llmConfigured = chatCompletionClient.isConfigured();
        return new HealthResponse(
                "UP",
                "DocuMind",
                version,
                Instant.now(),
                llmConfigured,
                llmConfigured ? "LLM" : "OFFLINE",
                llmConfigured ? llmProperties.model() : null,
                embeddingService.providerName());
    }

    public record HealthResponse(
            String status,
            String application,
            String version,
            Instant time,
            boolean llmConfigured,
            String answerMode,
            String llmModel,
            String embeddingProvider) {
    }
}
