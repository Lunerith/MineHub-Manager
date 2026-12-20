package com.minehub.backend;

import com.minehub.backend.instance.infrastructure.process.AgentConnection;
import com.minehub.backend.instance.infrastructure.process.model.RunInformation;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证后端 Agent 协议的认证, 身份校验和消息处理
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class AgentConnectionTests {

    private static final byte[] CREDENTIAL = "01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8);
    private static final Instant START = Instant.parse("2026-12-19T00:00:00Z");

    /** 验证认证后的心跳, 命令, 输出, 溢出和断连通知 */
    @Test
    void exchangesMessagesAndReportsDisconnect() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) {
            RunInformation info = new RunInformation("run-1", 123, START, server.getLocalPort());
            CompletableFuture<String> received = new CompletableFuture<>();
            Thread.ofVirtual().start(() -> {
                try (Socket socket = server.accept()) {
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                    assertArrayEquals(CREDENTIAL, input.readNBytes(input.readUnsignedShort()));
                    writeIdentity(output, info);
                    while (true) {
                        int type = input.readUnsignedByte();
                        if (type == 0) {
                            output.writeByte(4);
                            output.writeInt(0);
                            output.flush();
                        } else if (type == 1) {
                            received.complete(new String(input.readNBytes(input.readUnsignedShort()), StandardCharsets.UTF_8));
                            byte[] text = "游戏输出".getBytes(StandardCharsets.UTF_8);
                            output.writeByte(2);
                            output.writeInt(text.length);
                            output.write(text);
                            output.writeByte(3);
                            output.writeInt(0);
                            output.flush();
                            return;
                        } else throw new IOException("消息类型无效");
                    }
                } catch (Throwable exception) { received.completeExceptionally(exception); }
            });
            CompletableFuture<String> output = new CompletableFuture<>();
            CountDownLatch overflow = new CountDownLatch(1);
            CountDownLatch disconnected = new CountDownLatch(1);
            try (AgentConnection connection = AgentConnection.connect(info, CREDENTIAL,
                    bytes -> output.complete(new String(bytes, StandardCharsets.UTF_8)), overflow::countDown, disconnected::countDown)) {
                assertThrows(IOException.class, () -> connection.sendCommand("one\ntwo"));
                connection.sendCommand("list");
                assertEquals("list", received.get(5, TimeUnit.SECONDS));
                assertEquals("游戏输出", output.get(5, TimeUnit.SECONDS));
                assertTrue(overflow.await(5, TimeUnit.SECONDS));
                assertTrue(disconnected.await(5, TimeUnit.SECONDS));
            }
        }
    }

    /** 验证认证成功但进程身份不匹配时拒绝接管 */
    @Test
    void rejectsMismatchedIdentity() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) {
            RunInformation expected = new RunInformation("run-1", 123, START, server.getLocalPort());
            Thread.ofVirtual().start(() -> {
                try (Socket socket = server.accept()) {
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    input.readNBytes(input.readUnsignedShort());
                    writeIdentity(new DataOutputStream(socket.getOutputStream()),
                            new RunInformation("run-1", 124, START, server.getLocalPort()));
                } catch (IOException ignored) { }
            });
            assertThrows(IOException.class, () -> AgentConnection.connect(expected, CREDENTIAL, bytes -> { }, () -> { }, () -> { }));
        }
    }

    /**
     * 发送测试用 Agent 身份信息
     *
     * @param output 输出流
     * @param info   测试进程信息
     */
    private static void writeIdentity(DataOutputStream output, RunInformation info) throws IOException {
        output.writeByte(1);
        output.writeLong(info.pid());
        output.writeUTF(info.start().toString());
        output.writeUTF(info.runId());
        output.writeBoolean(false);
        output.flush();
    }
}
