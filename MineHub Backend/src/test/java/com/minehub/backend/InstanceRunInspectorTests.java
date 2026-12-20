package com.minehub.backend;

import com.minehub.backend.instance.infrastructure.process.model.RunInspection;

import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.process.model.RunInformation;
import com.minehub.backend.instance.infrastructure.process.InstanceRunInspector;
import com.minehub.backend.instance.infrastructure.enums.RunInspectionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 验证进程身份与 Agent 连接的保守判定
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceRunInspectorTests {

    @TempDir
    Path root;

    private final InstanceRunFiles files = new InstanceRunFiles();
    private final InstanceRunInspector inspector = new InstanceRunInspector(files);

    /** 验证 PID 不存在时标记已停止 */
    @Test
    void recognizesStoppedProcess() throws IOException {
        long missingPid = Integer.MAX_VALUE;
        assumeTrue(ProcessHandle.of(missingPid).isEmpty());
        Path directory = files.create(root, 1L);
        String runId = directory.getFileName().toString();
        files.writeInformation(root, 1L, new RunInformation(runId, missingPid, Instant.now(), 1234));
        assertEquals(RunInspectionStatus.STOPPED, inspect(1L, runId));
    }

    /** 验证无法打开但仍在系统进程列表中的 PID 不会被判为已停止 */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void rejectsProtectedProcessWhenHandleIsUnavailable() throws IOException {
        long systemPid = 4;
        boolean listed;
        try (var processes = ProcessHandle.allProcesses()) { listed = processes.anyMatch(process -> process.pid() == systemPid); }
        assumeTrue(listed && ProcessHandle.of(systemPid).isEmpty(), "当前环境未暴露无法打开的系统进程");
        Path directory = files.create(root, 6L);
        String runId = directory.getFileName().toString();
        files.writeInformation(root, 6L, new RunInformation(runId, systemPid, Instant.now(), 1234));
        assertEquals(RunInspectionStatus.IDENTITY_UNCONFIRMED, inspect(6L, runId));
    }

    /** 验证启动时间不匹配时不能接管 PID */
    @Test
    void rejectsChangedStartTime() throws IOException {
        Path directory = files.create(root, 2L);
        String runId = directory.getFileName().toString();
        Instant start = ProcessHandle.current().info().startInstant().orElseThrow();
        files.writeInformation(root, 2L, new RunInformation(runId, ProcessHandle.current().pid(), start.minusSeconds(1), 1234));
        assertEquals(RunInspectionStatus.IDENTITY_UNCONFIRMED, inspect(2L, runId));
    }

    /** 验证进程存在但 Agent 不可连接时保留连接异常 */
    @Test
    void reportsConnectionFailureForLiveProcess() throws IOException {
        Path directory = files.create(root, 3L);
        String runId = directory.getFileName().toString();
        int port;
        try (ServerSocket socket = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) { port = socket.getLocalPort(); }
        files.writeInformation(root, 3L, currentProcess(runId, port));
        assertEquals(RunInspectionStatus.CONNECTION_ERROR, inspect(3L, runId));
    }

    /** 验证凭据无法读取时身份不能确认 */
    @Test
    void rejectsMissingCredential() throws IOException {
        Path directory = files.create(root, 4L);
        String runId = directory.getFileName().toString();
        files.writeInformation(root, 4L, currentProcess(runId, 1234));
        Files.delete(directory.resolve("credential"));
        assertEquals(RunInspectionStatus.IDENTITY_UNCONFIRMED, inspect(4L, runId));
    }

    /** 验证 Agent 认证后返回其他运行标识时不能接管 */
    @Test
    void rejectsAgentIdentityMismatch() throws IOException {
        Path directory = files.create(root, 5L);
        String runId = directory.getFileName().toString();
        try (ServerSocket server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) {
            RunInformation information = currentProcess(runId, server.getLocalPort());
            files.writeInformation(root, 5L, information);
            Thread.ofVirtual().start(() -> {
                try (Socket socket = server.accept()) {
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    input.readNBytes(input.readUnsignedShort());
                    DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                    output.writeByte(1);
                    output.writeLong(information.pid());
                    output.writeUTF(information.start().toString());
                    output.writeUTF("other-run");
                    output.writeBoolean(false);
                    output.flush();
                } catch (IOException ignored) { }
            });
            assertEquals(RunInspectionStatus.IDENTITY_UNCONFIRMED, inspect(5L, runId));
        }
    }

    /**
     * 执行检查并确认失败结果不会返回连接
     *
     * @param id    实例 ID
     * @param runId 运行标识
     */
    private RunInspectionStatus inspect(Long id, String runId) {
        RunInspection result = inspector.inspect(root, id, runId, bytes -> { }, () -> { }, () -> { });
        assertNull(result.connection());
        return result.status();
    }

    /**
     * 为当前测试进程创建运行信息
     *
     * @param runId 运行标识
     * @param port  测试端口
     */
    private RunInformation currentProcess(String runId, int port) {
        return new RunInformation(runId, ProcessHandle.current().pid(), ProcessHandle.current().info().startInstant().orElseThrow(), port);
    }
}
