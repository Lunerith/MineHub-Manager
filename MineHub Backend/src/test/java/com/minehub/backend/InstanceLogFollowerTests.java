package com.minehub.backend;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.InstanceLogFollower;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 验证重连后的日志快照, 连续读取和变化提示
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceLogFollowerTests {

    @TempDir
    Path root;

    private final InstanceRunFiles runFiles = mock(InstanceRunFiles.class);
    private final InstanceMapper mapper = mock(InstanceMapper.class);
    private final MessageService messages = mock(MessageService.class);
    private final AtomicReference<Optional<String>> generation = new AtomicReference<>(Optional.of("current"));
    private final List<String> pushed = new CopyOnWriteArrayList<>();
    private InstanceLogService logs;
    private InstanceLogFollower follower;
    private Path file;

    /** 准备隔离日志目录和可观察的推送 */
    @BeforeEach
    void setUp() throws Exception {
        file = Files.createDirectories(root.resolve("instances/1/logs")).resolve("latest.log");
        when(runFiles.readLogGeneration(any(), eq(1L), eq("run"))).thenAnswer(call -> generation.get());
        when(mapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());
        doAnswer(call -> {
            if ("instance-log".equals(call.getArgument(1))) {
                java.util.Map<?, ?> data = call.getArgument(2);
                pushed.add((String) data.get("line"));
            }
            return null;
        }).when(messages).sendToTopic(anyString(), anyString(), any());
        logs = new InstanceLogService(messages, mapper);
        follower = new InstanceLogFollower(new MineHubProperties(root), runFiles, logs);
    }

    /** 停止文件读取线程 */
    @AfterEach
    void tearDown() { follower.shutdown(); }

    /** 验证历史最多返回 500 行, 快照期间追加不会重复或遗漏 */
    @Test
    void followsSnapshotAndConcurrentAppend() throws Exception {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 30000; i++) content.append("history-").append(i).append('\n');
        Files.writeString(file, content.toString());
        Files.writeString(file.resolveSibling("archive.gz"), "archive-only\n");
        follower.start(1L, "run");
        for (int i = 0; i < 200; i++) Files.writeString(file, "extra-" + i + "\n", StandardOpenOption.APPEND);
        await(() -> pushed.contains("extra-199"));
        for (int i = 0; i < 200; i++) assertEquals(1, java.util.Collections.frequency(pushed, "extra-" + i));
        assertFalse(pushed.contains("archive-only"));
        assertTrue(logs.getLogs(1L).lines().size() <= 500);
    }

    /** 验证 UTF-8 字节跨多次写入时只在完整换行后输出 */
    @Test
    void preservesSplitUtf8AndIncompleteLine() throws Exception {
        Files.writeString(file, "history\n");
        follower.start(1L, "run");
        await(() -> pushed.contains("history"));
        byte[] bytes = "中文日志\n".getBytes(StandardCharsets.UTF_8);
        Files.write(file, java.util.Arrays.copyOfRange(bytes, 0, 2), StandardOpenOption.APPEND);
        Thread.sleep(500);
        assertFalse(pushed.contains("中文日志"));
        Files.write(file, java.util.Arrays.copyOfRange(bytes, 2, bytes.length), StandardOpenOption.APPEND);
        await(() -> pushed.contains("中文日志"));
        assertEquals(1, java.util.Collections.frequency(pushed, "中文日志"));
    }

    /** 验证未确认本次运行之前不读取上一轮日志 */
    @Test
    void waitsForCurrentRunEvidence() throws Exception {
        generation.set(Optional.empty());
        Files.writeString(file, "previous-run\n");
        follower.start(1L, "run");
        await(() -> logs.getLogs(1L).notice() != null);
        assertFalse(pushed.contains("previous-run"));
        Files.writeString(file, "current-run\n", StandardOpenOption.TRUNCATE_EXISTING);
        generation.set(Optional.of("current"));
        await(() -> pushed.contains("current-run"));
        assertFalse(pushed.contains("previous-run"));
        assertTrue(logs.getLogs(1L).notice() == null || !logs.getLogs(1L).notice().contains("等待确认"));
    }

    /** 验证替换和截断会提示不连续并重新读取当前文件 */
    @Test
    void resynchronizesAfterReplacementAndTruncation() throws Exception {
        Files.writeString(file, "first-run-line\n");
        follower.start(1L, "run");
        await(() -> pushed.contains("first-run-line"));
        Files.move(file, file.resolveSibling("old.gz"), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(file, "replacement-line\n");
        await(() -> pushed.contains("replacement-line"));
        await(() -> logs.getLogs(1L).notice() != null && logs.getLogs(1L).notice().contains("不连续"));
        Files.writeString(file, "new\n", StandardOpenOption.TRUNCATE_EXISTING);
        await(() -> pushed.contains("new"));
        assertEquals(1, java.util.Collections.frequency(pushed, "first-run-line"));
    }

    /** 验证日志文件链接不能读取实例目录外的数据 */
    @Test
    void rejectsLogFileLinkOutsideInstance() throws Exception {
        Path outside = Files.writeString(root.resolve("outside.log"), "outside-secret\n");
        try { Files.createSymbolicLink(file, outside); }
        catch (java.io.IOException | UnsupportedOperationException | SecurityException exception) {
            assumeTrue(false, "当前环境不支持创建符号链接");
        }
        follower.start(1L, "run");
        await(() -> logs.getLogs(1L).notice() != null);
        assertTrue(logs.getLogs(1L).notice().contains("失败"));
        assertFalse(pushed.contains("outside-secret"));
    }

    /**
     * 等待异步日志条件成立
     *
     * @param condition 目标条件
     */
    private void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
        assertTrue(condition.getAsBoolean());
    }
}
