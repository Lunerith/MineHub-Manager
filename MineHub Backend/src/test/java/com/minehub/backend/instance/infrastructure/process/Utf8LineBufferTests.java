package com.minehub.backend.instance.infrastructure.process;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 验证日志字节跨块解析与长行截断
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
class Utf8LineBufferTests {

    /** 验证跨块 UTF-8, CRLF 和超长行 */
    @Test
    void decodesSplitCharactersAndReportsTruncation() {
        List<String> lines = new ArrayList<>();
        AtomicInteger truncated = new AtomicInteger();
        Utf8LineBuffer buffer = new Utf8LineBuffer(7, false, lines::add, truncated::incrementAndGet);
        byte[] bytes = "中文\r\nabcdefgh\n好\n".getBytes(StandardCharsets.UTF_8);
        buffer.append(ByteBuffer.wrap(bytes, 0, 2));
        buffer.append(ByteBuffer.wrap(bytes, 2, bytes.length - 2));
        assertEquals(List.of("中文", "abcdefg", "好"), lines);
        assertEquals(1, truncated.get());
    }

    /** 验证只丢弃开头未完整读取的行 */
    @Test
    void discardsOnlyInitialPartialLine() {
        List<String> lines = new ArrayList<>();
        Utf8LineBuffer buffer = new Utf8LineBuffer(20, true, lines::add, () -> { });
        buffer.append("partial".getBytes(StandardCharsets.UTF_8));
        buffer.append("-end\nnext\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("next"), lines);
    }
}
