package com.documind.document.parser;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

import com.documind.common.ApiException;
import org.springframework.http.HttpStatus;

/**
 * 纯文本解码：支持 UTF-8 / UTF-16 BOM，无 BOM 时优先严格 UTF-8，失败后回退 GB18030。
 */
final class TextDecoder {

    private static final Charset GB18030 = Charset.forName("GB18030");

    private TextDecoder() {
    }

    static String decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            return decodeWithFallback(bytes, 3, StandardCharsets.UTF_8);
        }
        if (startsWith(bytes, 0xFF, 0xFE)) {
            return decodeStrictOrThrow(bytes, 2, StandardCharsets.UTF_16LE);
        }
        if (startsWith(bytes, 0xFE, 0xFF)) {
            return decodeStrictOrThrow(bytes, 2, StandardCharsets.UTF_16BE);
        }
        return decodeWithFallback(bytes, 0, StandardCharsets.UTF_8);
    }

    private static String decodeWithFallback(byte[] bytes, int offset, Charset preferred) {
        try {
            return decodeStrict(bytes, offset, preferred);
        } catch (CharacterCodingException firstFailure) {
            try {
                return decodeStrict(bytes, offset, GB18030);
            } catch (CharacterCodingException secondFailure) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "TEXT_DECODE_FAILED",
                        "无法识别文本编码，请将文件转换为 UTF-8 或 GB18030 后重试");
            }
        }
    }

    private static String decodeStrictOrThrow(byte[] bytes, int offset, Charset charset) {
        try {
            return decodeStrict(bytes, offset, charset);
        } catch (CharacterCodingException exception) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "TEXT_DECODE_FAILED",
                    "文本文件编码与 BOM 标记不一致，请重新导出文件");
        }
    }

    private static String decodeStrict(byte[] bytes, int offset, Charset charset) throws CharacterCodingException {
        return charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset))
                .toString();
    }

    private static boolean startsWith(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((bytes[i] & 0xff) != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
