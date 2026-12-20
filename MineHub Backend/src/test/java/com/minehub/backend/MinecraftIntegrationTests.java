package com.minehub.backend;

import com.minehub.backend.instance.infrastructure.process.model.RunInformation;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceRecoveryService;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentProcessLauncher;
import com.minehub.backend.instance.infrastructure.process.AgentConnection;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceLogFollower;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.process.InstanceRunInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.FileVisitResult;
import java.nio.file.SimpleFileVisitor;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 使用隔离数据验证实际 Minecraft 服务端的后端重连和日志
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class MinecraftIntegrationTests {

    @TempDir
    Path root;

    /** 验证 Paper 启动, 后端强制退出, 重连日志和正常停止 */
    @Test
    @EnabledIfSystemProperty(named = "minehub.test.paper", matches = ".+")
    void reconnectsToRealPaperAndFollowsLogs() throws Exception {
        verifyServer(Path.of(System.getProperty("minehub.test.paper")).toAbsolutePath(), "paper");
    }

    /** 验证 Forge 启动, 后端强制退出, 重连日志和正常停止 */
    @Test
    @EnabledIfSystemProperty(named = "minehub.test.forge", matches = ".+")
    void reconnectsToRealForgeAndFollowsLogs() throws Exception {
        verifyServer(Path.of(System.getProperty("minehub.test.forge")).toAbsolutePath(), "forge");
    }

    /** 验证原版服务端的后端重连和日志 */
    @Test
    @EnabledIfSystemProperty(named = "minehub.test.vanilla", matches = ".+")
    void reconnectsToVanillaAndFollowsLogs() throws Exception {
        verifyServer(Path.of(System.getProperty("minehub.test.vanilla")).toAbsolutePath(), "vanilla");
    }

    /** 验证 Fabric 服务端的后端重连和日志 */
    @Test
    @EnabledIfSystemProperty(named = "minehub.test.fabric", matches = ".+")
    void reconnectsToFabricAndFollowsLogs() throws Exception {
        verifyServer(Path.of(System.getProperty("minehub.test.fabric")).toAbsolutePath(), "fabric");
    }

    /**
     * 运行隔离的真实服务端并验证重连日志
     *
     * @param artifact Paper JAR 或已安装 Forge 目录
     * @param type     核心类型
     */
    private void verifyServer(Path artifact, String type) throws Exception {
        Path instance = Files.createDirectories(root.resolve("instances/1"));
        Path launchArgument = artifact;
        if (type.equals("forge")) {
            copyDirectory(artifact.resolve("libraries"), instance.resolve("libraries"));
            Files.copy(artifact.resolve("user_jvm_args.txt"), instance.resolve("user_jvm_args.txt"));
            try (var jars = Files.newDirectoryStream(artifact, "forge-*-shim.jar")) {
                for (Path jar : jars) Files.copy(jar, instance.resolve(jar.getFileName()));
            }
            String argsName = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).startsWith("windows")
                    ? "win_args.txt" : "unix_args.txt";
            launchArgument = instance.resolve("libraries/net/minecraftforge/forge/1.21.4-54.1.22").resolve(argsName);
        } else if (type.equals("fabric") && System.getProperty("minehub.test.vanilla") != null) {
            Files.copy(Path.of(System.getProperty("minehub.test.vanilla")), instance.resolve("server.jar"));
        }
        assertTrue(Files.isRegularFile(launchArgument));
        Files.writeString(instance.resolve("eula.txt"), "eula=true\n");
        Files.writeString(instance.resolve("server.properties"), """
                server-ip=127.0.0.1
                server-port=0
                online-mode=false
                view-distance=2
                simulation-distance=2
                max-players=1
                spawn-protection=0
                """);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process backend = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                AgentBackendFixture.class.getName(), root.toString(), launchArgument.toString(), type)
                .redirectErrorStream(true).redirectOutput(root.resolve("backend-output").toFile()).start();
        InstanceRunFiles files = new InstanceRunFiles();
        ProcessHandle game = null;
        AgentSessionService restored = null;
        InstanceLogFollower follower = null;
        try {
            Path ready = root.resolve("backend-ready");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(200);
            while (!Files.exists(ready) && backend.isAlive() && System.nanoTime() < deadline) Thread.sleep(100);
            assertTrue(Files.exists(ready), () -> "测试服务端未就绪, 后端仍运行: " + backend.isAlive() + "\n" + failureDetails(files));
            String runId = files.readActive(root, 1L).orElseThrow();
            RunInformation info = files.readInformation(root, 1L, runId);
            game = ProcessHandle.of(info.pid()).orElseThrow();
            backend.destroyForcibly();
            assertTrue(backend.waitFor(10, TimeUnit.SECONDS));
            assertTrue(game.isAlive());
            Thread.sleep(1000);
            String offlineMarker = "minehub-offline-log-test";
            try (AgentConnection probe = AgentConnection.connect(info, files.readCredential(root, 1L, runId),
                    bytes -> { }, () -> { }, () -> { })) {
                probe.sendCommand("say " + offlineMarker);
                Path latest = instance.resolve("logs/latest.log");
                await(() -> {
                    try { return Files.exists(latest) && Files.readString(latest).contains(offlineMarker); }
                    catch (java.io.IOException exception) { return false; }
                }, 30);
            }
            Thread.sleep(500);
            InstanceMapper mapper = mock(InstanceMapper.class);
            when(mapper.selectList(null)).thenReturn(List.of(InstanceEntity.builder().id(1L).build()));
            when(mapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());
            MineHubProperties properties = new MineHubProperties(root);
            InstanceStateService states = new InstanceStateService(mock(MessageService.class));
            restored = new AgentSessionService(properties, new AgentProcessLauncher(files), files, new InstanceRunInspector(files), states);
            InstanceLogService logs = new InstanceLogService(mock(MessageService.class), mapper);
            follower = new InstanceLogFollower(properties, files, logs);
            new InstanceRecoveryService(mapper, properties, new InstanceOperationLocks(), states, files, restored, follower).run(null);
            assertEquals(InstanceState.RUNNING, states.getState(1L));
            await(() -> logs.getLogs(1L).lines().stream().anyMatch(line -> line.contains("Done (")), 30);
            await(() -> logs.getLogs(1L).lines().stream().anyMatch(line -> line.contains(offlineMarker)), 30);
            assertTrue(logs.getLogs(1L).lines().size() <= 500);
            String marker = "minehub-reconnect-log-test";
            restored.sendCommand(1L, "say " + marker);
            await(() -> logs.getLogs(1L).lines().stream().anyMatch(line -> line.contains(marker)), 30);
            states.markStopping(1L);
            assertFalse(restored.stop(1L));
            assertEquals(InstanceState.STOPPED, states.getState(1L));
            assertTrue(files.readActive(root, 1L).isEmpty());
        } finally {
            if (follower != null) follower.shutdown();
            if (restored != null) restored.shutdown();
            if (backend.isAlive()) { backend.destroyForcibly(); backend.waitFor(10, TimeUnit.SECONDS); }
            if (game == null) {
                try {
                    var active = files.readActive(root, 1L);
                    if (active.isPresent()) {
                        var info = files.readInformation(root, 1L, active.get());
                        var candidate = ProcessHandle.of(info.pid());
                        if (candidate.isPresent() && candidate.get().info().startInstant().filter(info.start()::equals).isPresent()) game = candidate.get();
                    }
                } catch (Exception ignored) { }
            }
            if (game != null && game.isAlive()) { game.destroyForcibly(); game.onExit().get(15, TimeUnit.SECONDS); }
        }
    }

    /**
     * 将测试安装的 Forge 依赖复制到隔离实例
     *
     * @param source 已安装依赖目录
     * @param target 隔离实例目录
     */
    private void copyDirectory(Path source, Path target) throws java.io.IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws java.io.IOException {
                Files.createDirectories(target.resolve(source.relativize(directory)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws java.io.IOException {
                Files.copy(file, target.resolve(source.relativize(file)), StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * 等待日志条件成立
     *
     * @param condition 日志条件
     * @param seconds   最长等待秒数
     */
    private void await(BooleanSupplier condition, long seconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(50);
        assertTrue(condition.getAsBoolean());
    }

    /**
     * 读取隔离测试的启动失败输出
     *
     * @param files 运行文件服务
     */
    private String failureDetails(InstanceRunFiles files) {
        try {
            var runId = files.readActive(root, 1L);
            if (runId.isPresent()) return new String(files.readOutputTail(root, 1L, runId.get(), 16384), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException ignored) { }
        try { return Files.readString(root.resolve("backend-output")); }
        catch (java.io.IOException ignored) { return "无法读取测试输出"; }
    }
}
