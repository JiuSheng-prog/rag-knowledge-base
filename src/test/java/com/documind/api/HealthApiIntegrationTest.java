package com.documind.api;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HealthApiIntegrationTest extends AbstractApiIntegrationTest {

    @Test
    void healthReportsOfflineModeAndHashEmbeddingWithoutApiKey() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.application").value("DocuMind"))
                .andExpect(jsonPath("$.version").value("1.0.0"))
                .andExpect(jsonPath("$.llmConfigured").value(false))
                .andExpect(jsonPath("$.answerMode").value("OFFLINE"))
                .andExpect(jsonPath("$.embeddingProvider").value("hash"))
                .andExpect(jsonPath("$.time").isString());
    }
}
