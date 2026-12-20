package com.minehub.backend.instance.infrastructure.process;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证日志目录事件的重新同步条件
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class LogWatchEventTests {

    /** 验证监听溢出及目标文件创建, 删除要求重新同步 */
    @Test
    void detectsOverflowAndReplacement() {
        WatchEvent<?> overflow = mock(WatchEvent.class);
        doReturn(StandardWatchEventKinds.OVERFLOW).when(overflow).kind();
        assertTrue(InstanceLogFollower.requiresResync(List.of(overflow)));
        WatchEvent<?> create = mock(WatchEvent.class);
        doReturn(StandardWatchEventKinds.ENTRY_CREATE).when(create).kind();
        doReturn(Path.of("latest.log")).when(create).context();
        assertTrue(InstanceLogFollower.requiresResync(List.of(create)));
        WatchEvent<?> other = mock(WatchEvent.class);
        doReturn(StandardWatchEventKinds.ENTRY_CREATE).when(other).kind();
        doReturn(Path.of("old.gz")).when(other).context();
        assertFalse(InstanceLogFollower.requiresResync(List.of(other)));
    }
}
