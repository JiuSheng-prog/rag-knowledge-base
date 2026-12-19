package com.documind.conversation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AskRequest(
        @NotBlank(message = "问题不能为空")
        @Size(max = 1000, message = "问题不能超过 1000 个字符")
        String question,
        @Min(value = 1, message = "topK 不能小于 1")
        @Max(value = 10, message = "topK 不能大于 10")
        Integer topK) {
}
