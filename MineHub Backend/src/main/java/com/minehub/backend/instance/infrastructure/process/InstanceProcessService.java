package com.minehub.backend.instance.infrastructure.process;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * 管理实例服务端进程的启动, 命令输入和停止
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Component
public class InstanceProcessService {

    private static final long STOP_TIMEOUT_SECONDS = 15;   // 优雅停止的等待时间
    private static final long FORCE_TIMEOUT_SECONDS = 5;   // 强制终止的等待时间

    private final Map<Long, ProcessSession> sessions = new ConcurrentHashMap<>();  // 运行中的实例进程

    /**
     * 启动实例进程并开始读取标准输出
     *
     * @param instanceId  实例 ID
     * @param directory   进程工作目录
     * @param command     启动命令
     * @param output      标准输出行回调
     * @param exitHandler 进程退出回调, 参数为退出码
     * @throws IOException 进程启动失败
     */
    public void start(Long instanceId, Path directory, List<String> command, Consumer<String> output, IntConsumer exitHandler) throws IOException {
        ProcessSession existing = sessions.get(instanceId);
        if (existing != null && existing.process.isAlive()) throw new BusinessException(ResultCode.CONFLICT, "实例进程已在运行");
        if (existing != null) sessions.remove(instanceId, existing);

        Process process = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .start();
        ProcessSession session = new ProcessSession(instanceId, process);
        sessions.put(instanceId, session);
        session.start(output, exitHandler, () -> sessions.remove(instanceId, session));
        log.info("实例进程启动成功, 实例 ID: {}, PID: {}", instanceId, process.pid());
    }

    /**
     * 判断实例进程是否仍在运行
     *
     * @param instanceId 实例 ID
     */
    public boolean isRunning(Long instanceId) {
        ProcessSession session = sessions.get(instanceId);
        return session != null && session.process.isAlive();
    }

    /**
     * 向实例进程写入一行命令
     *
     * @param instanceId 实例 ID
     * @param command    命令内容
     * @throws IOException 命令写入失败
     */
    public void sendCommand(Long instanceId, String command) throws IOException {
        ProcessSession session = sessions.get(instanceId);
        if (session == null || !session.process.isAlive()) throw new BusinessException(ResultCode.CONFLICT, "实例进程未运行");
        session.send(command);
    }

    /**
     * 先发送停止命令, 超时后强制终止进程
     *
     * @param instanceId 实例 ID
     * @return           进程是否仍在运行
     */
    public boolean stop(Long instanceId) {
        ProcessSession session = sessions.get(instanceId);
        if (session == null) return false;

        try { session.send("stop"); }
        catch (IOException exception) { log.warn("实例停止命令发送失败, 实例 ID: {}", instanceId, exception); }

        try {
            if (!session.process.waitFor(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                log.warn("实例未在等待时间内退出, 强制终止, 实例 ID: {}", instanceId);
                session.process.destroy();
                if (!session.process.waitFor(FORCE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) session.process.destroyForcibly();
            }
            session.awaitExitHandled();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            log.warn("等待实例进程退出被中断, 实例 ID: {}", instanceId);
        }
        return session.process.isAlive();
    }

    /** 应用关闭时并发执行正常停止流程 */
    @PreDestroy
    public void shutdown() {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Long instanceId : List.copyOf(sessions.keySet())) {
                executor.submit(() -> {
                    log.info("应用关闭, 停止实例进程, 实例 ID: {}", instanceId);
                    if (stop(instanceId)) log.warn("应用关闭时实例进程未能停止, 实例 ID: {}", instanceId);
                });
            }
        }
    }

    /** 封装单个实例进程及其读写线程 */
    private static final class ProcessSession {

        private final Long instanceId;
        private final Process process;
        private final BufferedWriter input;
        private final CompletableFuture<Void> exitHandled = new CompletableFuture<>();

        /**
         * 创建进程会话并打开命令输入流
         *
         * @param instanceId 实例 ID
         * @param process    实例进程
         */
        private ProcessSession(Long instanceId, Process process) {
            this.instanceId = instanceId;
            this.process = process;
            this.input = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), Charset.defaultCharset()));
        }

        /**
         * 启动标准输出读取线程和退出等待线程
         *
         * @param output      标准输出行回调
         * @param exitHandler 进程退出回调
         * @param cleanup     进程退出后的清理动作
         */
        private void start(Consumer<String> output, IntConsumer exitHandler, Runnable cleanup) {
            Thread.ofVirtual().name("instance-output-" + instanceId).start(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), Charset.defaultCharset()))) {
                    String line;
                    while ((line = reader.readLine()) != null) output.accept(line);
                } catch (IOException exception) {
                    log.warn("实例日志读取失败, 实例 ID: {}", instanceId, exception);
                }
            });

            Thread.ofVirtual().name("instance-exit-" + instanceId).start(() -> {
                try {
                    int code = process.waitFor();
                    log.info("实例进程已退出, 实例 ID: {}, 退出码: {}", instanceId, code);
                    exitHandler.accept(code);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException exception) {
                    log.warn("实例退出回调处理失败, 实例 ID: {}", instanceId, exception);
                } finally {
                    cleanup.run();
                    exitHandled.complete(null);
                }
            });
        }

        /**
         * 向进程写入一行命令
         *
         * @param command 命令内容
         * @throws IOException 命令写入失败
         */
        private void send(String command) throws IOException {
            synchronized (input) {
                input.write(command);
                input.newLine();
                input.flush();
            }
        }

        /** 等待退出回调处理完成, 避免调用方读到旧状态 */
        private void awaitExitHandled() {
            try { exitHandled.get(FORCE_TIMEOUT_SECONDS, TimeUnit.SECONDS); }
            catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            catch (ExecutionException | TimeoutException exception) { log.warn("等待实例退出回调超时, 实例 ID: {}", instanceId); }
        }
    }
}
