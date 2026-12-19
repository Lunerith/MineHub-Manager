package com.minehub.backend;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.instance.infrastructure.process.InstanceProcessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证实例进程的输出读取, 退出回调和命令输入校验
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceProcessServiceTests {

    @TempDir
    Path directory;

    /** 验证进程输出被逐行读取, 退出后回调退出码 */
    @Test
    void readsOutputAndHandlesExit() throws Exception {
        InstanceProcessService processService = new InstanceProcessService();
        String java = ProcessHandle.current().info().command().orElseThrow();
        BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        AtomicInteger exitCode = new AtomicInteger(-1);
        CountDownLatch exited = new CountDownLatch(1);

        processService.start(1L, directory, List.of(java, "-version"), lines::add, code -> {
            exitCode.set(code);
            exited.countDown();
        });

        assertTrue(exited.await(10, TimeUnit.SECONDS));
        assertEquals(0, exitCode.get());
        assertNotNull(lines.poll(10, TimeUnit.SECONDS));
        assertFalse(processService.isRunning(1L));
    }

    /** 验证关闭服务时先发送停止命令并等待进程正常退出 */
    @Test
    void stopsProcessGracefullyOnShutdown() throws Exception {
        Path source = directory.resolve("StopServer.java");
        Path marker = directory.resolve("stopped.txt");
        Files.writeString(source, """
                import java.nio.file.*;
                import java.util.Scanner;
                class StopServer {
                    public static void main(String[] args) throws Exception {
                        System.out.println("ready");
                        if (new Scanner(System.in).nextLine().equals("stop")) Files.writeString(Path.of(args[0]), "stopped");
                    }
                }
                """);
        InstanceProcessService processService = new InstanceProcessService();
        String java = ProcessHandle.current().info().command().orElseThrow();
        CountDownLatch ready = new CountDownLatch(1);
        processService.start(3L, directory, List.of(java, source.toString(), marker.toString()),
                line -> { if (line.equals("ready")) ready.countDown(); }, code -> { });
        try {
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            processService.shutdown();
            assertEquals("stopped", Files.readString(marker));
            assertFalse(processService.isRunning(3L));
        } finally {
            processService.shutdown();
        }
    }

    /** 验证进程退出后发送命令返回冲突错误 */
    @Test
    void rejectsCommandAfterExit() throws Exception {
        InstanceProcessService processService = new InstanceProcessService();
        String java = ProcessHandle.current().info().command().orElseThrow();
        CountDownLatch exited = new CountDownLatch(1);

        processService.start(2L, directory, List.of(java, "-version"), line -> { }, code -> exited.countDown());
        assertTrue(exited.await(10, TimeUnit.SECONDS));

        assertThrows(BusinessException.class, () -> processService.sendCommand(2L, "list"));
    }
}
