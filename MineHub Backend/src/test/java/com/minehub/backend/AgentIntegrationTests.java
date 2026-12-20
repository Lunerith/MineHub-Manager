package com.minehub.backend;

import com.minehub.backend.instance.infrastructure.process.model.AgentLaunch;
import com.minehub.backend.instance.infrastructure.process.model.RunInspection;
import com.minehub.backend.instance.infrastructure.enums.RunInspectionStatus;

import com.minehub.backend.instance.infrastructure.process.AgentProcessLauncher;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceLogFollower;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.process.InstanceRunInspector;
import com.minehub.backend.instance.infrastructure.process.model.RunInformation;
import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceRecoveryService;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 使用隔离 JVM 验证后端与实际 Agent 的通信
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class AgentIntegrationTests {

    @TempDir
    Path root;

    /** 验证首次连接超时后继续重连并接收迟到的就绪标记 */
    @Test
    void retriesInitialConnectionAndAcceptsLateReady() throws Exception {
        Path source = root.resolve("InitialRetryServer.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class InitialRetryServer {
                    public static void main(String[] args) {
                        Scanner input = new Scanner(System.in);
                        while (input.hasNextLine()) {
                            String command = input.nextLine();
                            if (command.equals("ready")) System.out.println("Done (test)");
                            if (command.equals("stop")) return;
                        }
                    }
                }
                """);
        var files = new InstanceRunFiles();
        var states = new InstanceStateService(mock(MessageService.class));
        var inspector = spy(new InstanceRunInspector(files));
        var available = new java.util.concurrent.atomic.AtomicBoolean();
        doAnswer(invocation -> available.get() ? invocation.callRealMethod()
                : new RunInspection(RunInspectionStatus.CONNECTION_ERROR, null))
                .when(inspector).inspect(any(), eq(1L), anyString(), any(), any(), any());
        var sessions = new AgentSessionService(new MineHubProperties(root), new AgentProcessLauncher(files), files, inspector, states);
        states.markStarting(1L);
        try {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            assertThrows(java.io.IOException.class, () -> sessions.start(1L, root.resolve("instances/1"),
                    List.of(java, source.toString()), line -> { }, notice -> { }, code -> { }));
            assertEquals(InstanceState.CONNECTION_ERROR, states.getState(1L));
            available.set(true);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while ((!sessions.isConnected(1L) || states.getState(1L) != InstanceState.STARTING)
                    && System.nanoTime() < deadline) Thread.sleep(20);
            assertTrue(sessions.isConnected(1L));
            assertEquals(InstanceState.STARTING, states.getState(1L));
            sessions.sendCommand(1L, "ready");
            while (states.getState(1L) != InstanceState.RUNNING && System.nanoTime() < deadline) Thread.sleep(20);
            assertEquals(InstanceState.RUNNING, states.getState(1L));
            assertFalse(sessions.stop(1L));
        } finally { sessions.shutdown(); }
    }

    /** 验证启动恢复时首次连接失败仍会重试并开始读取日志 */
    @Test
    void retriesRecoveryWhenAgentIsInitiallyUnavailable() throws Exception {
        Path source = root.resolve("RecoveryRetryServer.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class RecoveryRetryServer {
                    public static void main(String[] args) {
                        System.out.println("Done (test)");
                        Scanner input = new Scanner(System.in);
                        while (input.hasNextLine()) if (input.nextLine().equals("stop")) return;
                    }
                }
                """);
        var files = new InstanceRunFiles();
        var properties = new MineHubProperties(root);
        var firstStates = new InstanceStateService(mock(MessageService.class));
        var first = new AgentSessionService(properties, new AgentProcessLauncher(files), files, new InstanceRunInspector(files), firstStates);
        CountDownLatch ready = new CountDownLatch(1);
        firstStates.markStarting(1L);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        boolean alreadyReady = first.start(1L, root.resolve("instances/1"), List.of(java, source.toString()),
                line -> { if (line.contains("Done (")) ready.countDown(); }, notice -> { }, code -> { });
        if (!alreadyReady) assertTrue(ready.await(10, TimeUnit.SECONDS));
        String runId = files.readActive(root, 1L).orElseThrow();
        first.shutdown();

        var states = new InstanceStateService(mock(MessageService.class));
        var inspector = spy(new InstanceRunInspector(files));
        doReturn(new RunInspection(RunInspectionStatus.CONNECTION_ERROR, null))
                .doCallRealMethod().when(inspector).inspect(any(), eq(1L), eq(runId), any(), any(), any());
        var sessions = new AgentSessionService(properties, new AgentProcessLauncher(files), files, inspector, states);
        InstanceMapper mapper = mock(InstanceMapper.class);
        when(mapper.selectList(null)).thenReturn(List.of(InstanceEntity.builder().id(1L).build()));
        when(mapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());
        var logs = new InstanceLogService(mock(MessageService.class), mapper);
        var follower = spy(new InstanceLogFollower(properties, files, logs));
        CountDownLatch following = new CountDownLatch(1);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            following.countDown();
            return null;
        }).when(follower).start(eq(1L), eq(runId));
        try {
            new InstanceRecoveryService(mapper, properties, new InstanceOperationLocks(), states, files, sessions, follower).run(null);
            assertEquals(InstanceState.CONNECTION_ERROR, states.getState(1L));
            assertTrue(following.await(15, TimeUnit.SECONDS));
            assertEquals(InstanceState.RUNNING, states.getState(1L));
            assertTrue(sessions.isConnected(1L));
            assertFalse(sessions.stop(1L));
        } finally {
            sessions.shutdown();
            follower.shutdown();
        }
    }

    /** 验证连接中断后重新认证并恢复命令控制 */
    @Test
    void reconnectsAfterUnexpectedDisconnect() throws Exception {
        Path source = root.resolve("ReconnectServer.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class ReconnectServer {
                    public static void main(String[] args) {
                        System.out.println("Done (test)");
                        Scanner input = new Scanner(System.in);
                        while (input.hasNextLine()) if (input.nextLine().equals("stop")) return;
                    }
                }
                """);
        InstanceRunFiles files = new InstanceRunFiles();
        InstanceStateService states = new InstanceStateService(mock(MessageService.class));
        AgentSessionService sessions = new AgentSessionService(new MineHubProperties(root), new AgentProcessLauncher(files),
                files, new InstanceRunInspector(files), states);
        CountDownLatch ready = new CountDownLatch(1);
        states.markStarting(1L);
        try {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            boolean alreadyReady = sessions.start(1L, root.resolve("instances/1"), List.of(java, source.toString()),
                    line -> { if (line.contains("Done (")) ready.countDown(); }, notice -> { }, code -> { });
            if (!alreadyReady) assertTrue(ready.await(10, TimeUnit.SECONDS));
            states.markRunning(1L);
            var sessionsField = AgentSessionService.class.getDeclaredField("sessions");
            sessionsField.setAccessible(true);
            Object session = ((java.util.Map<?, ?>) sessionsField.get(sessions)).get(1L);
            var connectionField = session.getClass().getDeclaredField("connection");
            connectionField.setAccessible(true);
            Object connection = connectionField.get(session);
            var socketField = connection.getClass().getDeclaredField("socket");
            socketField.setAccessible(true);
            ((java.net.Socket) socketField.get(connection)).close();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (states.getState(1L) != InstanceState.CONNECTION_ERROR && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals(InstanceState.CONNECTION_ERROR, states.getState(1L));
            while (states.getState(1L) != InstanceState.RUNNING && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals(InstanceState.RUNNING, states.getState(1L));
            assertTrue(sessions.isConnected(1L));
            assertFalse(sessions.stop(1L));
        } finally { sessions.shutdown(); }
    }

    /** 测试异常结束时仅清理本次隔离运行对应的进程 */
    @AfterEach
    void cleanupProcess() throws Exception {
        InstanceRunFiles files = new InstanceRunFiles();
        var active = files.readActive(root, 1L);
        if (active.isEmpty()) return;
        RunInformation info;
        try { info = files.readInformation(root, 1L, active.get()); }
        catch (java.io.IOException exception) { return; }
        var candidate = ProcessHandle.of(info.pid());
        if (candidate.isPresent() && candidate.get().isAlive()
                && candidate.get().info().startInstant().filter(info.start()::equals).isPresent()) {
            candidate.get().destroyForcibly();
            candidate.get().onExit().get(10, TimeUnit.SECONDS);
        }
    }

    /** 验证进程未创建时释放本次占用的运行标记 */
    @Test
    void releasesMarkerWhenProcessCannotStart() throws Exception {
        InstanceRunFiles files = new InstanceRunFiles();
        AgentProcessLauncher launcher = new AgentProcessLauncher(files);
        assertThrows(java.io.IOException.class, () -> launcher.launch(root, 2L, List.of(root.resolve("missing-java").toString(), "-version")));
        assertTrue(files.readActive(root, 2L).isEmpty());
    }

    /** 验证数据目录包含等号时仍能加载 Agent */
    @Test
    void startsWhenDataDirectoryContainsEquals() throws Exception {
        Path data = Files.createDirectory(root.resolve("data=mine hub"));
        Path source = root.resolve("EqualsServer.java");
        Files.writeString(source, "class EqualsServer { public static void main(String[] args) throws Exception { Thread.sleep(30000); } }");
        InstanceRunFiles files = new InstanceRunFiles();
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AgentLaunch launch = new AgentProcessLauncher(files).launch(data, 11L, List.of(java, source.toString()));
        Process process = launch.process();
        try {
            Path info = data.resolve("instances/11/.minehub/runs").resolve(launch.runId()).resolve("process.properties");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (!Files.exists(info) && process.isAlive() && System.nanoTime() < deadline) Thread.sleep(20);
            assertTrue(Files.exists(info));
            assertEquals(process.pid(), files.readInformation(data, 11L, launch.runId()).pid());
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
            files.releaseActive(data, 11L, launch.runId());
        }
    }

    /** 验证重连日志不会读取上一轮尚未轮转的文件 */
    @Test
    void waitsForAgentEvidenceBeforeReadingCurrentLog() throws Exception {
        Path logsDirectory = Files.createDirectories(root.resolve("instances/1/logs"));
        Files.writeString(logsDirectory.resolve("latest.log"), "previous-run\n");
        Path source = root.resolve("LogServer.java");
        Files.writeString(source, """
                import java.nio.file.*;
                class LogServer {
                    public static void main(String[] args) throws Exception {
                        Thread.sleep(2500);
                        Files.move(Path.of("logs/latest.log"), Path.of("logs/old.gz"));
                        Files.writeString(Path.of("logs/latest.log"), "current-run\\n");
                        Thread.sleep(30000);
                    }
                }
                """);
        InstanceRunFiles files = new InstanceRunFiles();
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AgentLaunch launch = new AgentProcessLauncher(files).launch(root, 1L, List.of(java, source.toString()));
        InstanceMapper mapper = mock(InstanceMapper.class);
        when(mapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());
        InstanceLogService logs = new InstanceLogService(mock(MessageService.class), mapper);
        InstanceLogFollower follower = new InstanceLogFollower(new MineHubProperties(root), files, logs);
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (!Files.exists(root.resolve("instances/1/.minehub/runs").resolve(launch.runId()).resolve("process.properties"))
                    && launch.process().isAlive() && System.nanoTime() < deadline) Thread.sleep(20);
            assertTrue(launch.process().isAlive());
            assertTrue(files.readLogGeneration(root, 1L, launch.runId()).isEmpty());
            follower.start(1L, launch.runId());
            while (logs.getLogs(1L).notice() == null && System.nanoTime() < deadline) Thread.sleep(20);
            assertNotNull(logs.getLogs(1L).notice());
            assertFalse(logs.getLogs(1L).lines().contains("previous-run"));
            while (!logs.getLogs(1L).lines().contains("current-run") && System.nanoTime() < deadline) Thread.sleep(20);
            assertTrue(logs.getLogs(1L).lines().contains("current-run"));
            assertFalse(logs.getLogs(1L).lines().contains("previous-run"));
        } finally {
            follower.shutdown();
            if (launch.process().isAlive()) launch.process().destroyForcibly();
            launch.process().waitFor(10, TimeUnit.SECONDS);
            files.releaseActive(root, 1L, launch.runId());
        }
    }

    /** 验证 Agent 未加载时可查看私有进程输出 */
    @Test
    void exposesFailureOutputWhenJvmCannotStart() throws Exception {
        InstanceRunFiles files = new InstanceRunFiles();
        InstanceStateService states = new InstanceStateService(mock(MessageService.class));
        AgentSessionService sessions = new AgentSessionService(new MineHubProperties(root), new AgentProcessLauncher(files),
                files, new InstanceRunInspector(files), states);
        List<String> output = new java.util.concurrent.CopyOnWriteArrayList<>();
        states.markStarting(1L);
        try {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            assertThrows(java.io.IOException.class, () -> sessions.start(1L, root.resolve("instances/1"),
                    List.of(java, "-MineHubInvalidOption"), output::add, notice -> { }, code -> { }));
            assertTrue(output.stream().anyMatch(line -> line.contains("启动失败")));
            assertTrue(output.size() > 1);
        } finally { sessions.shutdown(); }
    }

    /** 验证服务端忽略停止命令时按超时策略终止已认证进程 */
    @Test
    void stopsUnresponsiveAuthenticatedProcessAfterTimeout() throws Exception {
        Path source = root.resolve("Server.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class Server {
                    public static void main(String[] args) {
                        System.out.println("Done (test)");
                        Scanner input = new Scanner(System.in);
                        while (input.hasNextLine()) input.nextLine();
                    }
                }
                """);
        InstanceRunFiles files = new InstanceRunFiles();
        InstanceStateService states = new InstanceStateService(mock(MessageService.class));
        AgentSessionService sessions = new AgentSessionService(new MineHubProperties(root), new AgentProcessLauncher(files),
                files, new InstanceRunInspector(files), states);
        CountDownLatch ready = new CountDownLatch(1);
        states.markStarting(1L);
        try {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            boolean alreadyReady = sessions.start(1L, root.resolve("instances/1"), List.of(java, source.toString()),
                    line -> { if (line.contains("Done (")) ready.countDown(); }, notice -> { }, code -> { });
            if (!alreadyReady) assertTrue(ready.await(10, TimeUnit.SECONDS));
            assertFalse(sessions.stop(1L));
            assertTrue(files.readActive(root, 1L).isEmpty());
        } finally { sessions.shutdown(); }
    }

    /** 验证后端进程被强制结束后, 新后端仍可接管并停止游戏进程 */
    @Test
    void reconnectsAfterBackendProcessIsKilled() throws Exception {
        Path source = root.resolve("Server.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class Server {
                    public static void main(String[] args) {
                        System.out.println("Done (test)");
                        Scanner input = new Scanner(System.in);
                        while (input.hasNextLine()) {
                            if (input.nextLine().equals("stop")) return;
                        }
                    }
                }
                """);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process backend = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                AgentBackendFixture.class.getName(), root.toString(), source.toString())
                .redirectErrorStream(true).redirectOutput(root.resolve("backend-output").toFile()).start();
        try {
            Path ready = root.resolve("backend-ready");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (!Files.exists(ready) && backend.isAlive() && System.nanoTime() < deadline) Thread.sleep(50);
            assertTrue(Files.exists(ready), () -> "测试后端未就绪, 进程仍在运行: " + backend.isAlive());
            InstanceRunFiles files = new InstanceRunFiles();
            String runId = files.readActive(root, 1L).orElseThrow();
            RunInformation info = files.readInformation(root, 1L, runId);
            ProcessHandle game = ProcessHandle.of(info.pid()).orElseThrow();
            backend.destroyForcibly();
            assertTrue(backend.waitFor(10, TimeUnit.SECONDS));
            assertTrue(game.isAlive());
            Thread.sleep(500);
            InstanceMapper mapper = mock(InstanceMapper.class);
            when(mapper.selectList(null)).thenReturn(List.of(InstanceEntity.builder().id(1L).build()));
            InstanceStateService states = new InstanceStateService(mock(MessageService.class));
            MineHubProperties properties = new MineHubProperties(root);
            AgentSessionService restored = new AgentSessionService(properties, new AgentProcessLauncher(files),
                    files, new InstanceRunInspector(files), states);
            InstanceLogService logs = new InstanceLogService(mock(MessageService.class), mapper);
            InstanceLogFollower follower = new InstanceLogFollower(properties, files, logs);
            try {
                new InstanceRecoveryService(mapper, properties, new InstanceOperationLocks(), states, files, restored, follower).run(null);
                assertEquals(InstanceState.RUNNING, states.getState(1L));
                states.markStopping(1L);
                assertFalse(restored.stop(1L));
                assertEquals(InstanceState.STOPPED, states.getState(1L));
                assertTrue(files.readActive(root, 1L).isEmpty());
            } finally { follower.shutdown(); restored.shutdown(); }
        } finally {
            if (backend.isAlive()) {
                backend.destroyForcibly();
                backend.waitFor(10, TimeUnit.SECONDS);
            }
        }
    }

    /** 验证启动, 认证, 命令, 断开重连和停止 */
    @Test
    void connectsToAgentAndReconnects() throws Exception {
        InstanceRunFiles runFiles = new InstanceRunFiles();
        Path source = root.resolve("Server.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class Server {
                    public static void main(String[] args) {
                        System.out.println("Done (test)");
                        byte[] message = "中文日志\\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        for (byte value : message) System.out.write(value);
                        System.out.flush();
                        Scanner input = new Scanner(System.in);
                        while (input.hasNextLine()) {
                            String line = input.nextLine();
                            System.out.println("received:" + line);
                            if (line.equals("stop")) return;
                        }
                    }
                }
                """);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        AgentProcessLauncher launcher = new AgentProcessLauncher(runFiles);
        MineHubProperties properties = new MineHubProperties(root);
        InstanceStateService firstStates = new InstanceStateService(mock(MessageService.class));
        InstanceRunInspector inspector = new InstanceRunInspector(runFiles);
        AgentSessionService first = new AgentSessionService(properties, launcher, runFiles, inspector, firstStates);
        CountDownLatch ready = new CountDownLatch(1);
        CountDownLatch received = new CountDownLatch(1);
        CountDownLatch unicode = new CountDownLatch(1);
        firstStates.markStarting(1L);
        boolean alreadyReady = first.start(1L, root.resolve("instances/1"),
                List.of(java, "-Djava.net.preferIPv6Addresses=system", source.toString()), line -> {
            if (line.contains("Done (")) ready.countDown();
            if (line.contains("received:list")) received.countDown();
            if (line.equals("中文日志")) unicode.countDown();
        }, notice -> { }, code -> { });
        String runId = runFiles.readActive(root, 1L).orElseThrow();
        RunInformation info = runFiles.readInformation(root, 1L, runId);
        ProcessHandle process = ProcessHandle.of(info.pid()).orElseThrow();
        try {
            if (!alreadyReady) assertTrue(ready.await(15, TimeUnit.SECONDS));
            assertTrue(unicode.await(15, TimeUnit.SECONDS));
            firstStates.markRunning(1L);
            assertThrows(java.io.IOException.class, () -> launcher.launch(root, 1L, List.of(java, source.toString())));
            first.sendCommand(1L, "list");
            assertTrue(received.await(15, TimeUnit.SECONDS));
            first.shutdown();
            Thread.sleep(200);
            assertTrue(process.isAlive());
            InstanceRunFiles restoredFiles = new InstanceRunFiles();
            InstanceMapper mapper = mock(InstanceMapper.class);
            when(mapper.selectList(null)).thenReturn(List.of(InstanceEntity.builder().id(1L).build()));
            InstanceStateService states = new InstanceStateService(mock(MessageService.class));
            AgentSessionService restored = new AgentSessionService(properties, launcher, restoredFiles,
                    new InstanceRunInspector(restoredFiles), states);
            InstanceLogService logs = new InstanceLogService(mock(MessageService.class), mapper);
            InstanceLogFollower follower = new InstanceLogFollower(properties, restoredFiles, logs);
            try {
                new InstanceRecoveryService(mapper, properties, new InstanceOperationLocks(), states, restoredFiles, restored, follower).run(null);
                assertEquals(InstanceState.RUNNING, states.getState(1L));
                restored.sendCommand(1L, "list");
                states.markStopping(1L);
                assertFalse(restored.stop(1L));
                assertEquals(InstanceState.STOPPED, states.getState(1L));
            } finally { follower.shutdown(); restored.shutdown(); }
            assertTrue(runFiles.readActive(root, 1L).isEmpty());
        } finally {
            first.shutdown();
            if (process.isAlive()) {
                process.destroyForcibly();
                process.onExit().get(10, TimeUnit.SECONDS);
            }
        }
    }
}
