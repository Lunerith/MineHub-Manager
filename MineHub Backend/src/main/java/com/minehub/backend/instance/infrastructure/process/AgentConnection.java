package com.minehub.backend.instance.infrastructure.process;

import static com.minehub.agent.protocol.AgentProtocol.MAX_FRAME;
import static com.minehub.agent.protocol.AgentProtocol.AUTHENTICATED;
import static com.minehub.agent.protocol.AgentProtocol.HEARTBEAT;
import static com.minehub.agent.protocol.AgentProtocol.COMMAND;
import static com.minehub.agent.protocol.AgentProtocol.OUTPUT;
import static com.minehub.agent.protocol.AgentProtocol.OUTPUT_LOST;
import static com.minehub.agent.protocol.AgentProtocol.HEARTBEAT_ACK;

import com.minehub.backend.instance.infrastructure.process.model.RunInformation;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 维护经过认证的实例 Agent 连接和心跳
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public final class AgentConnection implements AutoCloseable {

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 25000;
    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private final Consumer<byte[]> onOutput;
    private final Runnable onOverflow;
    private final Runnable onDisconnected;
    private final boolean ready;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("minehub-agent-heartbeat").factory());

    private AgentConnection(Socket socket, DataInputStream input, DataOutputStream output,
                            Consumer<byte[]> onOutput, Runnable onOverflow, Runnable onDisconnected, boolean ready) {
        this.socket = socket;
        this.input = input;
        this.output = output;
        this.onOutput = onOutput;
        this.onOverflow = onOverflow;
        this.onDisconnected = onDisconnected;
        this.ready = ready;
    }

    /**
     * 认证并核对 Agent 返回的进程身份
     *
     * @param information    已保存的运行信息
     * @param credential     本次运行凭据
     * @param onOutput       输出字节回调
     * @param onOverflow     输出丢失回调
     * @param onDisconnected 非主动断开回调
     * @return               已认证连接
     * @throws IOException 连接, 认证或身份校验失败
     */
    public static AgentConnection connect(RunInformation information, byte[] credential, Consumer<byte[]> onOutput,
                                          Runnable onOverflow, Runnable onDisconnected) throws IOException {
        if (information == null || credential == null || credential.length < 32 || credential.length > 256
                || onOutput == null || onOverflow == null || onDisconnected == null
                || information.port() < 1 || information.port() > 65535) throw new IOException("Agent 连接参数无效");
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), information.port()), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(CONNECT_TIMEOUT_MS);
            DataInputStream input = new DataInputStream(socket.getInputStream());
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeShort(credential.length);
            output.write(credential);
            output.flush();
            if (input.readUnsignedByte() != AUTHENTICATED) throw new IOException("Agent 认证失败");
            long pid = input.readLong();
            Instant start = Instant.parse(input.readUTF());
            String runId = input.readUTF();
            boolean ready = input.readBoolean();
            if (pid != information.pid() || !start.equals(information.start()) || !runId.equals(information.runId())) {
                throw new IdentityMismatchException();
            }
            socket.setSoTimeout(READ_TIMEOUT_MS);
            AgentConnection connection = new AgentConnection(socket, input, output, onOutput, onOverflow, onDisconnected, ready);
            connection.heartbeat.scheduleAtFixedRate(connection::sendHeartbeat, 0, 10, TimeUnit.SECONDS);
            Thread.ofVirtual().start(connection::readFrames);
            return connection;
        } catch (IOException | RuntimeException exception) {
            try { socket.close(); } catch (IOException ignored) { }
            if (exception instanceof IOException ioException) throw ioException;
            if (exception instanceof DateTimeParseException) throw new IdentityMismatchException();
            throw exception;
        }
    }

    /** 获取认证时 Agent 捕获的就绪状态 */
    public boolean isReady() { return ready; }

    /** 获取连接是否仍然开放 */
    public boolean isOpen() { return !closed.get(); }

    /**
     * 向 Agent 发送一行命令, 发送失败时不自动重试
     *
     * @param command 实例命令
     * @throws IOException 连接或写入失败
     */
    public synchronized void sendCommand(String command) throws IOException {
        if (command == null || command.isBlank() || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            throw new IOException("实例命令无效");
        }
        byte[] bytes = command.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FRAME || closed.get()) throw new IOException("实例命令无效或连接已关闭");
        try {
            output.writeByte(COMMAND);
            output.writeShort(bytes.length);
            output.write(bytes);
            output.flush();
        } catch (IOException exception) {
            disconnect(true);
            throw exception;
        }
    }

    /** 主动断开连接并停止心跳 */
    @Override
    public void close() { disconnect(false); }

    /** 读取输出和心跳响应, 错误时标记连接中断 */
    private void readFrames() {
        try {
            while (!closed.get()) {
                int type = input.readUnsignedByte();
                int size = input.readInt();
                if (size < 0 || size > MAX_FRAME || (type != OUTPUT && type != OUTPUT_LOST && type != HEARTBEAT_ACK)
                        || (type != OUTPUT && size != 0)) throw new IOException("Agent 消息无效");
                byte[] content = input.readNBytes(size);
                if (content.length != size) throw new IOException("Agent 消息不完整");
                if (type == OUTPUT) onOutput.accept(content);
                else if (type == OUTPUT_LOST) onOverflow.run();
            }
        } catch (IOException | RuntimeException exception) {
            disconnect(true);
        }
    }

    /** 定期发送心跳, 写入失败时关闭连接 */
    private synchronized void sendHeartbeat() {
        if (closed.get()) return;
        try {
            output.writeByte(HEARTBEAT);
            output.flush();
        } catch (IOException exception) {
            disconnect(true);
        }
    }

    /**
     * 关闭套接字并通知意外断开
     *
     * @param unexpected 是否为意外断开
     */
    private void disconnect(boolean unexpected) {
        if (!closed.compareAndSet(false, true)) return;
        heartbeat.shutdownNow();
        try { socket.close(); } catch (IOException ignored) { }
        if (unexpected) onDisconnected.run();
    }

    /**
     * 标识 Agent 返回的身份与保存信息不一致
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    public static final class IdentityMismatchException extends IOException {

        /** 创建进程身份不匹配异常 */
        private IdentityMismatchException() { super("Agent 进程身份不匹配"); }
    }
}
