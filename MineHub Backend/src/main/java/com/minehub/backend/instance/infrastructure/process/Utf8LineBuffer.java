package com.minehub.backend.instance.infrastructure.process;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * 将跨块 UTF-8 字节按完整行输出并限制单行长度
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
final class Utf8LineBuffer {

    private final int limit;
    private final Consumer<String> output;
    private final Runnable onTruncated;
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private boolean discardPartial;
    private boolean truncated;

    /**
     * 创建日志行缓存
     *
     * @param limit          单行字节上限
     * @param discardPartial 是否先丢弃未完整读取的行
     * @param output         完整行回调
     * @param onTruncated    长行截断回调
     */
    Utf8LineBuffer(int limit, boolean discardPartial, Consumer<String> output, Runnable onTruncated) {
        if (limit <= 0) throw new IllegalArgumentException("日志行长度上限无效");
        this.limit = limit;
        this.discardPartial = discardPartial;
        this.output = output;
        this.onTruncated = onTruncated;
    }

    /**
     * 接收新的输出字节
     *
     * @param bytes 输出字节
     */
    void append(byte[] bytes) { append(ByteBuffer.wrap(bytes)); }

    /**
     * 接收缓冲区中剩余的输出字节
     *
     * @param bytes 输出缓冲区
     */
    synchronized void append(ByteBuffer bytes) {
        while (bytes.hasRemaining()) {
            byte value = bytes.get();
            if (discardPartial) {
                if (value == '\n') discardPartial = false;
                continue;
            }
            if (value == '\n') {
                String line = pending.toString(StandardCharsets.UTF_8);
                if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                output.accept(line);
                if (truncated) onTruncated.run();
                pending.reset();
                truncated = false;
            } else if (pending.size() < limit) pending.write(value);
            else truncated = true;
        }
    }
}
