package com.minehub.backend.instance.infrastructure.process;

import com.minehub.backend.instance.infrastructure.process.model.AgentLaunch;
import com.minehub.backend.instance.infrastructure.process.model.AgentRecovery;
import com.minehub.backend.instance.infrastructure.process.model.RunInformation;
import com.minehub.backend.instance.infrastructure.process.model.RunInspection;
import com.minehub.backend.instance.infrastructure.enums.RunInspectionStatus;

import static com.minehub.agent.protocol.AgentProtocol.READY_MARK;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.application.port.InstanceProcessEvents;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * 管理游戏 JVM 内 Agent 的连接, 命令和进程退出
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentSessionService {

    private static final long CONNECT_TIMEOUT_SECONDS = 30;
    private static final long STOP_TIMEOUT_SECONDS = 15;
    private static final long FORCE_TIMEOUT_SECONDS = 5;
    private static final int MAX_LINE_BYTES = 65536;
    private final MineHubProperties properties;
    private final AgentProcessLauncher launcher;
    private final InstanceRunFiles runFiles;
    private final InstanceRunInspector inspector;
    private final InstanceProcessEvents states;
    private final Map<Long, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicBoolean shuttingDown = new AtomicBoolean();

    /**
     * 启动实例并等待 Agent 认证
     *
     * @param id          实例 ID
     * @param directory   实例目录
     * @param command     Java 启动参数
     * @param output      启动输出回调
     * @param notice      日志连续性提示回调
     * @param exitHandler 进程退出回调
     * @return            认证时是否已捕获服务端就绪标记
     * @throws IOException 启动或连接失败
     */
    public boolean start(Long id, Path directory, List<String> command, Consumer<String> output, Consumer<String> notice,
                         IntConsumer exitHandler) throws IOException {
        if (shuttingDown.get() || sessions.containsKey(id)) throw new IOException("实例会话不可启动");
        Path root = properties.getDataDirectory();
        Path expected = root.resolve(InstanceConstants.DIRECTORY).resolve(id.toString());
        if (directory == null || !directory.toAbsolutePath().normalize().equals(expected)) throw new IOException("实例工作目录无效");
        AgentLaunch launched = launcher.launch(root, id, command);
        AtomicBoolean readySeen = new AtomicBoolean();
        AtomicBoolean retryingStart = new AtomicBoolean();
        Session session = new Session(id, launched.runId(), launched.process().toHandle(), launched.process(), line -> {
            output.accept(line);
            if (line.contains(READY_MARK)) {
                readySeen.set(true);
                if (retryingStart.get()) states.markReady(id);
            }
        }, notice, exitHandler);
        session.readySeen = readySeen;
        if (sessions.putIfAbsent(id, session) != null) throw new IOException("实例会话已存在");
        if (shuttingDown.get()) {
            session.detached.set(true);
            sessions.remove(id, session);
            throw new IOException("后端正在关闭");
        }
        try { watch(session); }
        catch (RuntimeException exception) {
            states.markIdentityUnconfirmed(id);
            throw new IOException("无法监控实例进程", exception);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(CONNECT_TIMEOUT_SECONDS);
        RunInspectionStatus last = RunInspectionStatus.IDENTITY_UNCONFIRMED;
        while (!shuttingDown.get() && session.handle.isAlive() && System.nanoTime() < deadline) {
            RunInspection result = inspector.inspect(root, id, session.runId,
                    session.lines::append, session.overflow, () -> disconnected(session));
            last = result.status();
            if (last == RunInspectionStatus.CONNECTED) {
                session.connection = result.connection();
                if (!session.connection.isOpen() || session.detached.get()) {
                    session.connection.close();
                    break;
                }
                return session.connection.isReady();
            }
            if (last == RunInspectionStatus.STOPPED) break;
            try { Thread.sleep(100); }
            catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("等待 Agent 连接被中断", exception);
            }
        }
        if (session.handle.isAlive() && !shuttingDown.get()) {
            if (last == RunInspectionStatus.IDENTITY_UNCONFIRMED) states.markIdentityUnconfirmed(id);
            else {
                states.markConnectionError(id);
                if (last == RunInspectionStatus.CONNECTION_ERROR || last == RunInspectionStatus.CONNECTED) {
                    retryingStart.set(true);
                    reconnect(session);
                    throw new AgentConnectionPendingException();
                }
            }
        } else if (!session.handle.isAlive()) {
            appendFailureOutput(root, id, session.runId, output);
        }
        throw new IOException("实例 Agent 未能连接");
    }

    /**
     * 恢复已有 Agent 连接并注册进程退出监控
     *
     * @param id          实例 ID
     * @param runId       运行标识
     * @param exitHandler 进程退出回调
     * @param onConnected 首次连接恢复回调
     * @return            身份检查结果
     */
    public AgentRecovery recover(Long id, String runId, IntConsumer exitHandler, Runnable onConnected) {
        Path root = properties.getDataDirectory();
        try {
            RunInformation info = runFiles.readInformation(root, id, runId);
            ProcessHandle handle = ProcessHandle.of(info.pid()).orElse(null);
            if (handle == null) {
                RunInspection checked = inspector.inspect(root, id, runId, bytes -> { }, () -> { }, () -> { });
                if (checked.connection() != null) checked.connection().close();
                return new AgentRecovery(checked.status() == RunInspectionStatus.CONNECTED
                        ? RunInspectionStatus.IDENTITY_UNCONFIRMED : checked.status(), false);
            }
            AtomicBoolean readySeen = new AtomicBoolean();
            Session session = new Session(id, runId, handle, null, line -> {
                if (line.contains(READY_MARK)) {
                    readySeen.set(true);
                    states.markReady(id);
                }
            }, notice -> { }, exitHandler);
            session.readySeen = readySeen;
            RunInspection result = inspector.inspect(root, id, runId, session.lines::append, () -> { }, () -> disconnected(session));
            if (result.status() == RunInspectionStatus.CONNECTION_ERROR) {
                if (shuttingDown.get() || sessions.putIfAbsent(id, session) != null) return new AgentRecovery(result.status(), false);
                session.onConnected = onConnected;
                try { watch(session); }
                catch (RuntimeException exception) {
                    sessions.remove(id, session);
                    throw exception;
                }
                reconnect(session);
                return new AgentRecovery(result.status(), false);
            }
            if (result.status() != RunInspectionStatus.CONNECTED) return new AgentRecovery(result.status(), false);
            session.connection = result.connection();
            if (shuttingDown.get() || sessions.putIfAbsent(id, session) != null) {
                session.connection.close();
                return new AgentRecovery(RunInspectionStatus.CONNECTION_ERROR, false);
            }
            boolean connected = session.connection.isOpen();
            if (!connected) session.onConnected = onConnected;
            try { watch(session); }
            catch (RuntimeException exception) {
                sessions.remove(id, session);
                session.connection.close();
                throw exception;
            }
            if (!connected) {
                reconnect(session);
                return new AgentRecovery(RunInspectionStatus.CONNECTION_ERROR, false);
            }
            return new AgentRecovery(RunInspectionStatus.CONNECTED, session.connection.isReady() || readySeen.get());
        } catch (IOException | RuntimeException exception) {
            log.warn("实例会话恢复失败, 实例 ID: {}", id, exception);
            return new AgentRecovery(RunInspectionStatus.IDENTITY_UNCONFIRMED, false);
        }
    }

    /**
     * 判断当前会话对应的进程是否仍然存在
     *
     * @param id 实例 ID
     */
    public boolean isRunning(Long id) {
        Session session = sessions.get(id);
        return session != null && session.handle.isAlive();
    }

    /**
     * 判断恢复会话是否仍有认证连接
     *
     * @param id 实例 ID
     */
    public boolean isConnected(Long id) {
        Session session = sessions.get(id);
        return session != null && session.connection != null && session.connection.isOpen() && session.handle.isAlive();
    }

    /**
     * 判断恢复会话是否已捕获就绪标记
     *
     * @param id 实例 ID
     */
    public boolean isReady(Long id) {
        Session session = sessions.get(id);
        return session != null && (session.connection != null && session.connection.isReady()
                || session.readySeen != null && session.readySeen.get());
    }

    /**
     * 通过认证连接发送实例命令
     *
     * @param id      实例 ID
     * @param command 命令内容
     * @throws IOException 连接或命令发送失败
     */
    public void sendCommand(Long id, String command) throws IOException {
        Session session = sessions.get(id);
        if (session == null || session.connection == null || !session.handle.isAlive()) {
            throw new BusinessException(ResultCode.CONFLICT, "实例进程未连接");
        }
        session.connection.sendCommand(command);
    }

    /**
     * 发送正常停止命令并等待进程退出
     *
     * @param id 实例 ID
     * @return   进程是否仍存在或无法确认
     */
    public boolean stop(Long id) {
        Session session = sessions.get(id);
        if (session == null) {
            try { return runFiles.readActive(properties.getDataDirectory(), id).isPresent(); }
            catch (IOException exception) { return true; }
        }
        try {
            if (session.connection == null) return session.handle.isAlive();
            session.connection.sendCommand("stop");
            session.handle.onExit().get(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            session.exitHandled.get(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException exception) {
            forceStop(session);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Exception exception) {
            log.warn("实例停止未完成, 实例 ID: {}", id, exception);
        }
        return session.handle.isAlive();
    }

    /**
     * 按既有超时策略终止已认证且身份仍匹配的进程
     *
     * @param session 实例会话
     */
    private void forceStop(Session session) {
        try {
            if (!canTerminate(session)) return;
            log.warn("实例停止超时, 尝试终止进程, 实例 ID: {}", session.id);
            session.handle.destroy();
            try { session.handle.onExit().get(FORCE_TIMEOUT_SECONDS, TimeUnit.SECONDS); }
            catch (TimeoutException exception) {
                if (canTerminate(session)) session.handle.destroyForcibly();
            }
            if (!session.handle.isAlive()) session.exitHandled.get(FORCE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Exception exception) {
            log.warn("实例进程终止失败, 实例 ID: {}", session.id, exception);
        }
    }

    /**
     * 在终止进程前再次核对认证连接和操作系统进程身份
     *
     * @param session 实例会话
     */
    private boolean canTerminate(Session session) throws IOException {
        if (session.detached.get() || session.connection == null || !session.connection.isOpen() || !session.handle.isAlive()) return false;
        RunInformation info = runFiles.readInformation(properties.getDataDirectory(), session.id, session.runId);
        return info.pid() == session.handle.pid() && session.handle.info().startInstant().filter(info.start()::equals).isPresent();
    }

    /** 应用关闭时断开 Agent 连接, 不停止游戏进程 */
    @PreDestroy
    public void shutdown() {
        shuttingDown.set(true);
        for (Session session : sessions.values()) {
            session.detached.set(true);
            if (session.connection != null) session.connection.close();
        }
        sessions.clear();
    }

    /**
     * 注册进程退出后的状态更新和运行标记清理
     *
     * @param session 实例会话
     */
    private void watch(Session session) {
        session.handle.onExit().whenComplete((handle, failure) -> {
            try {
                if (session.detached.get()) return;
                if (session.connection != null) session.connection.close();
                if (failure != null || handle == null || handle.isAlive()) {
                    states.markIdentityUnconfirmed(session.id);
                    return;
                }
                try { runFiles.releaseActive(properties.getDataDirectory(), session.id, session.runId); }
                catch (IOException exception) {
                    log.warn("实例运行标记清理失败, 实例 ID: {}", session.id, exception);
                    states.markIdentityUnconfirmed(session.id);
                    return;
                }
                int code = session.process == null ? -1 : session.process.exitValue();
                session.exitHandler.accept(code);
            } finally {
                sessions.remove(session.id, session);
                session.exitHandled.complete(null);
            }
        });
    }

    /**
     * 连接意外中断时保留进程和运行标记
     *
     * @param session 实例会话
     */
    private void disconnected(Session session) {
        if (!shuttingDown.get() && !session.detached.get() && session.handle.isAlive()
                && !states.isStopping(session.id)) {
            states.markConnectionError(session.id);
            session.overflow.run();
            reconnect(session);
        }
    }

    /**
     * 在进程仍存在时重新验证身份并恢复连接
     *
     * @param session 实例会话
     */
    private void reconnect(Session session) {
        if (!session.reconnecting.compareAndSet(false, true)) return;
        Thread.ofVirtual().start(() -> {
            try {
                while (!shuttingDown.get() && !session.detached.get() && session.handle.isAlive()
                        && sessions.get(session.id) == session) {
                    Thread.sleep(1000);
                    if (shuttingDown.get() || session.detached.get() || sessions.get(session.id) != session) return;
                    RunInspection result = inspector.inspect(properties.getDataDirectory(), session.id, session.runId,
                            session.lines::append, session.overflow, () -> disconnected(session));
                    if (result.status() == RunInspectionStatus.IDENTITY_UNCONFIRMED) {
                        states.markIdentityUnconfirmed(session.id);
                        return;
                    }
                    if (result.status() != RunInspectionStatus.CONNECTED) continue;
                    AgentConnection connection = result.connection();
                    session.connection = connection;
                    if (shuttingDown.get() || session.detached.get() || sessions.get(session.id) != session) {
                        connection.close();
                        return;
                    }
                    if (connection.isOpen()) {
                        states.restoreConnection(session.id, connection.isReady()
                                || session.readySeen != null && session.readySeen.get());
                        if (session.onConnected != null) {
                            session.onConnected.run();
                            if (connection.isOpen()) session.onConnected = null;
                        }
                        if (connection.isOpen()) return;
                        states.markConnectionError(session.id);
                    }
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                session.reconnecting.set(false);
                if (!shuttingDown.get() && !session.detached.get() && session.handle.isAlive()
                        && sessions.get(session.id) == session
                        && (session.connection == null || !session.connection.isOpen())
                        && states.isConnectionError(session.id)) {
                    reconnect(session);
                }
            }
        });
    }

    /**
     * 从私有进程输出文件读取有限的启动失败提示
     *
     * @param root   数据根目录
     * @param id     实例 ID
     * @param runId  运行标识
     * @param output 日志回调
     */
    private void appendFailureOutput(Path root, Long id, String runId, Consumer<String> output) {
        try {
            byte[] bytes = runFiles.readOutputTail(root, id, runId, MAX_LINE_BYTES);
            output.accept("[MineHub] 启动失败, 以下为进程输出末尾");
            new String(bytes, StandardCharsets.UTF_8).lines().limit(100).forEach(output);
        } catch (IOException exception) { log.warn("实例启动失败输出读取失败, 实例 ID: {}", id, exception); }
    }

    /**
     * 保存已认证的实例进程会话
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    private static final class Session {
        private final Long id;
        private final String runId;
        private final ProcessHandle handle;
        private final Process process;
        private final IntConsumer exitHandler;
        private final Utf8LineBuffer lines;
        private final Runnable overflow;
        private final AtomicBoolean detached = new AtomicBoolean();
        private final AtomicBoolean reconnecting = new AtomicBoolean();
        private final CompletableFuture<Void> exitHandled = new CompletableFuture<>();
        private volatile AgentConnection connection;
        private AtomicBoolean readySeen;
        private Runnable onConnected;

        /**
         * 创建实例进程会话
         *
         * @param id          实例 ID
         * @param runId       运行标识
         * @param handle      进程句柄
         * @param process     新建进程, 恢复会话时为空
         * @param output      日志行回调
         * @param notice      日志提示回调
         * @param exitHandler 退出回调
         */
        private Session(Long id, String runId, ProcessHandle handle, Process process, Consumer<String> output,
                        Consumer<String> notice, IntConsumer exitHandler) {
            this.id = id;
            this.runId = runId;
            this.handle = handle;
            this.process = process;
            this.exitHandler = exitHandler;
            this.lines = new Utf8LineBuffer(MAX_LINE_BYTES, false, output, () -> {
                String message = "[MineHub] 输出行过长, 已截断";
                output.accept(message);
                notice.accept(message);
            });
            this.overflow = () -> {
                String message = "[MineHub] 实时输出已丢失";
                output.accept(message);
                notice.accept(message);
            };
        }
    }

}
