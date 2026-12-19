package com.documind.common;

import java.time.Instant;
import java.util.Map;

/**
 * 统一 API 错误响应。
 */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        Map<String, String> fieldErrors) {
}
