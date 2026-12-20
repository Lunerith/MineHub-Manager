package com.minehub.agent;

import static com.minehub.agent.protocol.AgentProtocol.MAX_FRAME;
import static com.minehub.agent.protocol.AgentProtocol.OUTPUT;
import static com.minehub.agent.protocol.AgentProtocol.READY_MARK;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * 在游戏 JVM 中提供经过认证的本机控制连接
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public final class MineHubAgent {

    static final int QUEUE_CAPACITY = 1024;

    private MineHubAgent() { }

    /**
     * 在游戏入口执行前启动本机通信服务
     *
     * @param argument 私有运行目录路径
     */
    public static void premain(String argument) throws Exception {
        if (argument == null || argument.isBlank()) throw new IllegalArgumentException("缺少 Agent 运行目录");
        Path directory = Path.of(argument).toAbsolutePath().normalize();
        AgentRunFiles.verifyPrivate(directory, true);
        AgentRunFiles.verifyPrivate(directory.resolve("run-id"), false);
        AgentRunFiles.verifyPrivate(directory.resolve("credential"), false);
        UserPrincipal owner = Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS);
        if (!owner.equals(Files.getOwner(directory.resolve("run-id"), LinkOption.NOFOLLOW_LINKS))
                || !owner.equals(Files.getOwner(directory.resolve("credential"), LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Agent 运行路径所有者不一致");
        }
        String runId = Files.readString(directory.resolve("run-id"), StandardCharsets.UTF_8).trim();
        byte[] credential = Files.readAllBytes(directory.resolve("credential"));
        if (runId.isBlank() || runId.length() > 128 || credential.length < 32 || credential.length > 256) {
            throw new IllegalArgumentException("Agent 运行信息无效");
        }

        try { LogGeneration.observe(directory); }
        catch (IOException | RuntimeException ignored) { }

        ServerSocket server = new ServerSocket();
        server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        PipedInputStream input = new PipedInputStream(65536);
        PipedOutputStream commands = new PipedOutputStream(input);
        BlockingQueue<byte[]> commandQueue = new ArrayBlockingQueue<>(128);
        Thread.ofVirtual().start(() -> writeCommands(commands, commandQueue));
        OutputHub hub = new OutputHub();
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        System.setIn(input);
        System.setOut(new PrintStream(new Output(originalOut, hub), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new Output(originalErr, hub), true, StandardCharsets.UTF_8));
        Thread.ofPlatform().daemon().name("minehub-output-limit").start(() -> AgentOutputLimit.run(directory, hub));

        Instant start = ProcessHandle.current().info().startInstant().orElseThrow();
        String endpoint = "port=" + server.getLocalPort() + "\npid=" + ProcessHandle.current().pid()
                + "\nstart=" + start + "\nrunId=" + runId + "\n";
        AgentRunFiles.writeInformation(directory, "process.properties", endpoint);
        AgentRunFiles.writeInformation(directory, "endpoint", endpoint);
        Thread.ofPlatform().daemon().name("minehub-agent-accept").start(() -> AgentServer.accept(server, credential, runId, start, commandQueue, hub));
    }







    /**
     * 由固定线程向游戏输入命令, 避免重连时管道写入线程失效
     *
     * @param commands 游戏标准输入
     * @param queue    待发送命令
     */
    private static void writeCommands(PipedOutputStream commands, BlockingQueue<byte[]> queue) {
        try {
            while (true) {
                commands.write(queue.take());
                commands.write('\n');
                commands.flush();
            }
        } catch (IOException ignored) {
            // 游戏不再读取标准输入时结束线程
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }







    /**
     * 将游戏输出复制到原输出和有界队列
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    private static final class Output extends OutputStream {
        private final PrintStream original;
        private final OutputHub hub;

        /**
         * 创建输出转发器
         *
         * @param original 原输出流
         * @param hub      输出缓存
         */
        private Output(PrintStream original, OutputHub hub) {
            this.original = original;
            this.hub = hub;
        }

        /**
         * 转发单字节输出
         *
         * @param value 输出字节
         */
        @Override
        public void write(int value) { write(new byte[]{(byte) value}, 0, 1); }

        /**
         * 转发输出字节块
         *
         * @param bytes  输出内容
         * @param offset 起始位置
         * @param length 输出长度
         */
        @Override
        public void write(byte[] bytes, int offset, int length) {
            original.write(bytes, offset, length);
            hub.publish(bytes, offset, length);
        }

        /** 刷新原输出流 */
        @Override
        public void flush() { original.flush(); }
    }

    /**
     * 在首次连接前缓存启动输出并跟踪服务端就绪标记
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    static final class OutputHub {
        private static final byte[] READY = READY_MARK.getBytes(StandardCharsets.UTF_8);
        private final ArrayDeque<Frame> pending = new ArrayDeque<>();
        private AgentServer.Client active;
        private boolean attached;
        private boolean dropped;
        private boolean ready;
        private int matched;

        /**
         * 登记经过认证的连接并发送首次连接前的缓存
         *
         * @param client 已认证连接
         */
        synchronized boolean attach(AgentServer.Client client) {
            if (active != null) return false;
            active = client;
            if (!attached) {
                while (!pending.isEmpty()) client.queue.offer(pending.removeFirst());
                if (dropped) client.dropped.set(true);
                attached = true;
            }
            return true;
        }

        /**
         * 移除已断开的连接
         *
         * @param client 已断开的连接
         */
        synchronized void detach(AgentServer.Client client) { if (active == client) active = null; }

        /** 获取是否已捕获服务端就绪标记 */
        synchronized boolean isReady() { return ready; }

        /**
         * 保留有限输出并识别跨块的就绪标记
         *
         * @param bytes  输出内容
         * @param offset 起始位置
         * @param length 内容长度
         */
        synchronized void publish(byte[] bytes, int offset, int length) {
            for (int i = offset; i < offset + length && !ready; i++) {
                matched = bytes[i] == READY[matched] ? matched + 1 : bytes[i] == READY[0] ? 1 : 0;
                if (matched == READY.length) ready = true;
            }
            for (int index = offset; index < offset + length; index += MAX_FRAME) {
                int size = Math.min(MAX_FRAME, offset + length - index);
                byte[] chunk = new byte[size];
                System.arraycopy(bytes, index, chunk, 0, size);
                Frame frame = new Frame(OUTPUT, chunk);
                if (active != null) {
                    if (!active.queue.offer(frame)) active.dropped.set(true);
                } else if (!attached) {
                    if (pending.size() == QUEUE_CAPACITY) dropped = true;
                    else pending.addLast(frame);
                }
            }
        }
    }



    /**
     * 保存待发送的输出或心跳消息
     *
     * @param type  消息类型
     * @param bytes 消息内容
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    record Frame(int type, byte[] bytes) { }
}
