package com.documind.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 文本切分参数。默认值：最少 500 字符、最多 800 字符、相邻分块重叠 100 字符。
 */
@ConfigurationProperties(prefix = "app.chunking")
public record ChunkingProperties(int minChars, int maxChars, int overlapChars) {

    public ChunkingProperties {
        if (minChars < 1) {
            throw new IllegalArgumentException("app.chunking.min-chars 必须大于 0");
        }
        if (maxChars < minChars) {
            throw new IllegalArgumentException("app.chunking.max-chars 不能小于 min-chars");
        }
        if (overlapChars < 0 || overlapChars >= minChars) {
            throw new IllegalArgumentException("app.chunking.overlap-chars 必须大于等于 0 且小于 min-chars");
        }
        if (maxChars - overlapChars < 2) {
            throw new IllegalArgumentException("app.chunking.max-chars 与 overlap-chars 的差值至少为 2");
        }
    }
}
