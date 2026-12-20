package com.minehub.agent;

import com.minehub.agent.MineHubAgent.Frame;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.minehub.agent.protocol.AgentProtocol.AUTHENTICATED;
import static com.minehub.agent.protocol.AgentProtocol.COMMAND;
import static com.minehub.agent.protocol.AgentProtocol.HEARTBEAT;
import static com.minehub.agent.protocol.AgentProtocol.HEARTBEAT_ACK;
import static com.minehub.agent.protocol.AgentProtocol.MAX_FRAME;
import static com.minehub.agent.protocol.AgentProtocol.OUTPUT_LOST;
import static com.minehub.agent.MineHubAgent.QUEUE_CAPACITY;

/**
 * 接收并管理 Agent 的本机认证连接
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
final class AgentServer {

    private static final int HANDSHAKE_TIMEOUT_MS = 5000;
    private static final int CONNECTION_TIMEOUT_MS = 30000;

    /**
     * 接收连接并在独立线程中执行认证
     *
     * @param server     本机监听套接字
     * @param credential 预期凭据
     * @param runId      本次运行标识
     * @param start      进程启动时间
     * @param commands   待发送命令
     * @param hub        输出与连接状态
     */
    static void accept(ServerSocket server, byte[] credential, String runId, Instant start, BlockingQueue<byte[]> commands, MineHubAgent.OutputHub hub) {
        Semaphore slots = new Semaphore(32);
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept();
                if (!slots.tryAcquire()) {
                    socket.close();
                    continue;
                }
                Thread.ofVirtual().start(() -> {
                    try { serve(socket, credential, runId, start, commands, hub); }
                    finally { slots.release(); }
                });
            } catch (IOException exception) {
                break;
            }
        }
    }

    /**
     * 认证连接后处理命令和心跳
     *
     * @param socket     客户端连接
     * @param credential 预期凭据
     * @param runId      本次运行标识
     * @param start      进程启动时间
     * @param commands   待发送命令
     * @param hub        输出与连接状态
     */
    private static void serve(Socket socket, byte[] credential, String runId, Instant start, BlockingQueue<byte[]> commands, MineHubAgent.OutputHub hub) {
        Client client = null;
        Thread writer = null;
        try (socket) {
            socket.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            DataInputStream input = new DataInputStream(socket.getInputStream());
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            int length = input.readUnsignedShort();
            if (length > 256) return;
            byte[] supplied = input.readNBytes(length);
            if (supplied.length != length || !MessageDigest.isEqual(credential, supplied)) return;
            client = new Client(socket, output);
            if (!hub.attach(client)) return;
            output.writeByte(AUTHENTICATED);
            output.writeLong(ProcessHandle.current().pid());
            output.writeUTF(start.toString());
            output.writeUTF(runId);
            output.writeBoolean(hub.isReady());
            output.flush();
            socket.setSoTimeout(CONNECTION_TIMEOUT_MS);
            Client current = client;
            writer = Thread.ofVirtual().start(current::writeOutput);
            while (!socket.isClosed()) {
                int type = input.readUnsignedByte();
                if (type == HEARTBEAT) {
                    if (!client.queue.offer(new Frame(HEARTBEAT_ACK, new byte[0]))) client.dropped.set(true);
                    continue;
                }
                if (type != COMMAND) return;
                int size = input.readUnsignedShort();
                if (size == 0 || size > MAX_FRAME) return;
                byte[] command = input.readNBytes(size);
                if (command.length != size) return;
                for (byte value : command) if (value == '\n' || value == '\r') return;
                if (!commands.offer(command)) return;
            }
        } catch (IOException ignored) {
            // 断开连接后等待后端重新认证
        } finally {
            if (writer != null) writer.interrupt();
            if (client != null) hub.detach(client);
        }
    }

    /**
     * 缓存并异步发送游戏输出
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    static final class Client {
        private final Socket socket;
        private final DataOutputStream output;
        final BlockingQueue<Frame> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
        final AtomicBoolean dropped = new AtomicBoolean();

        /**
         * 创建认证连接的输出状态
         *
         * @param socket 连接套接字
         * @param output 连接输出流
         */
        private Client(Socket socket, DataOutputStream output) {
            this.socket = socket;
            this.output = output;
        }

        /** 异步发送输出并报告队列溢出 */
        private void writeOutput() {
            try {
                while (!socket.isClosed()) {
                    Frame frame = queue.take();
                    if (dropped.getAndSet(false)) {
                        output.writeByte(OUTPUT_LOST);
                        output.writeInt(0);
                    }
                    output.writeByte(frame.type());
                    output.writeInt(frame.bytes().length);
                    output.write(frame.bytes());
                    output.flush();
                }
            } catch (IOException exception) {
                try { socket.close(); } catch (IOException ignored) { }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
