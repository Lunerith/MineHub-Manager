package com.minehub.backend;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.instance.application.service.InstanceControlService;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.application.service.InstanceLaunchCommandFactory;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceRunProtection;
import com.minehub.backend.instance.application.service.InstanceService;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.AgentConnectionPendingException;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 验证实例启停编排中的状态流转, 启动校验和命令转发
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceControlServiceTests {

    @TempDir
    Path dataDirectory;

    private final MessageService messageService = mock(MessageService.class);
    private final InstanceMapper instanceMapper = mock(InstanceMapper.class);
    private final CoreService coreService = mock(CoreService.class);
    private final JavaRuntimeMapper runtimeMapper = mock(JavaRuntimeMapper.class);
    private final JavaRuntimeInstaller installer = mock(JavaRuntimeInstaller.class);
    private final InstanceConfigFiles configFiles = mock(InstanceConfigFiles.class);
    private final AgentSessionService processService = mock(AgentSessionService.class);

    private InstanceStateService stateService;
    private InstanceControlService controlService;
    private InstanceService instanceService;
    private Path instanceDirectory;

    /** 准备可启动的实例记录和实例目录 */
    @BeforeEach
    void setUp() throws IOException {
        stateService = new InstanceStateService(messageService);
        InstanceOperationLocks operationLocks = new InstanceOperationLocks();
        InstanceRunProtection protection = new InstanceRunProtection(new InstanceRunFiles(), new MineHubProperties(dataDirectory));
        InstanceLogService logService = new InstanceLogService(messageService, instanceMapper);
        controlService = new InstanceControlService(new InstanceLaunchCommandFactory(coreService, runtimeMapper, installer, configFiles,
                new MineHubProperties(dataDirectory)), instanceMapper, operationLocks, protection, stateService, logService, processService);
        instanceService = new InstanceService(instanceMapper, coreService, runtimeMapper, installer, configFiles,
                processService, operationLocks, protection, stateService, logService, mock(InstanceReferences.class), new MineHubProperties(dataDirectory));

        instanceDirectory = dataDirectory.resolve("instances/1");
        Files.createDirectories(instanceDirectory);
        Files.writeString(instanceDirectory.resolve("paper.jar"), "core");

        when(instanceMapper.selectById(1L)).thenReturn(InstanceEntity.builder()
                .id(1L).name("主服").coreId(2L).javaId(3L).port(25565).build());
        when(coreService.requireCore(2L)).thenReturn(CoreEntity.builder().id(2L).fileName("paper.jar").build());
        when(runtimeMapper.selectById(3L)).thenReturn(JavaRuntimeEntity.builder()
                .id(3L).majorVersion(21).javaPath("runtimes/temurin-21/bin/java.exe").build());
        when(configFiles.resolveDirectory(any(), eq(1L))).thenReturn(instanceDirectory);
        when(configFiles.readEula(instanceDirectory)).thenReturn(true);
    }

    /** 每个用例结束后停止异步任务 */
    @AfterEach
    void tearDown() {
        controlService.shutdown();
    }

    /** 验证启动后等待 Done 日志再标记运行中并推送日志 */
    @Test
    void startsAfterDoneLog() throws Exception {
        controlService.start(1L);
        assertEquals(InstanceState.STARTING, stateService.getState(1L));

        CapturedCallbacks callbacks = captureStart();
        callbacks.output().accept("[12:00:00] [Server thread/INFO]: Done (1.234s)! For help, type \"help\"");

        awaitState(InstanceState.RUNNING);
        verify(messageService, atLeastOnce()).sendToTopic(eq("instances/1/logs"), eq("instance-log"), any());
    }

    /** 验证日志提示由独立回调决定, 不依赖日志文案 */
    @Test
    void forwardsNoticeSeparatelyFromOutput() throws Exception {
        controlService.start(1L);
        CapturedCallbacks callbacks = captureStart();
        callbacks.output().accept("[MineHub] 实时输出已丢失");
        verify(messageService, never()).sendToTopic(eq("instances/1/logs"), eq("instance-log-notice"), any());
        callbacks.notice().accept("其他连续性提示");
        verify(messageService).sendToTopic(eq("instances/1/logs"), eq("instance-log-notice"),
                eq(java.util.Map.of("id", 1L, "notice", "其他连续性提示")));
    }

    /** 验证进程在就绪前退出时标记异常 */
    @Test
    void marksErrorWhenProcessExitsBeforeReady() throws Exception {
        controlService.start(1L);

        CapturedCallbacks callbacks = captureStart();
        callbacks.exit().accept(1);

        awaitState(InstanceState.ERROR);
    }

    /** 验证重连先于超时异常返回时不会把已恢复状态标记为错误 */
    @Test
    void keepsRecoveredStateWhenInitialConnectionTimesOut() throws Exception {
        doAnswer(invocation -> {
            stateService.markConnectionError(1L);
            stateService.restoreConnection(1L, false);
            throw new AgentConnectionPendingException();
        }).when(processService).start(eq(1L), any(), anyList(), any(), any(), any());
        controlService.start(1L);
        verify(processService, timeout(3000)).start(eq(1L), any(), anyList(), any(), any(), any());
        verify(messageService, after(300).never()).sendToTopic(eq("instances"), eq("instance-state"),
                eq(java.util.Map.of("id", 1L, "state", "error")));
        assertEquals(InstanceState.STARTING, stateService.getState(1L));
    }

    /** 验证主动停止期间的退出回调不会覆盖停止状态 */
    @Test
    void preservesStoppingStateOnProcessExit() throws Exception {
        controlService.start(1L);
        CapturedCallbacks callbacks = captureStart();
        callbacks.output().accept("Done (1s)");
        awaitState(InstanceState.RUNNING);
        stateService.markStopping(1L);

        callbacks.exit().accept(0);
        assertEquals(InstanceState.STOPPING, stateService.getState(1L));
    }

    /** 验证停止任务与退出回调并发时不会提前允许删除 */
    @Test
    void keepsStoppingWhileExitAndStopTaskOverlap() throws Exception {
        CountDownLatch stopping = new CountDownLatch(1);
        CountDownLatch finishStop = new CountDownLatch(1);
        when(processService.stop(1L)).thenAnswer(invocation -> {
            stopping.countDown();
            assertTrue(finishStop.await(3, TimeUnit.SECONDS));
            return false;
        });
        controlService.start(1L);
        CapturedCallbacks callbacks = captureStart();
        callbacks.output().accept("Done (1s)");
        awaitState(InstanceState.RUNNING);
        try {
            controlService.stop(1L);
            assertTrue(stopping.await(3, TimeUnit.SECONDS));
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                executor.submit(() -> callbacks.exit().accept(0)).get(3, TimeUnit.SECONDS);
                assertEquals(InstanceState.STOPPING, stateService.getState(1L));
                assertThrows(BusinessException.class, () -> instanceService.delete(1L));
            }
        } finally { finishStop.countDown(); }
        awaitState(InstanceState.STOPPED);
    }

    /** 验证未同意 EULA 时拒绝启动 */
    @Test
    void rejectsStartWithoutEula() throws Exception {
        when(configFiles.readEula(instanceDirectory)).thenReturn(false);

        BusinessException exception = assertThrows(BusinessException.class, () -> controlService.start(1L));
        assertEquals(ResultCode.CONFLICT.getCode(), exception.getCode());
        assertEquals(InstanceState.STOPPED, stateService.getState(1L));
        verifyNoInteractions(processService);
    }

    /** 验证 Agent 的 Java 运行基线 */
    @Test
    void rejectsJavaBelow21() {
        when(runtimeMapper.selectById(3L)).thenReturn(JavaRuntimeEntity.builder()
                .id(3L).majorVersion(17).javaPath("runtimes/temurin-17/bin/java.exe").build());
        assertEquals(ResultCode.CONFLICT.getCode(), assertThrows(BusinessException.class, () -> controlService.start(1L)).getCode());
        verifyNoInteractions(processService);
    }

    /** 验证 Paper 使用已经验证过的控制台参数 */
    @Test
    void addsPaperConsoleOption() throws Exception {
        when(coreService.requireCore(2L)).thenReturn(CoreEntity.builder().id(2L).fileName("paper.jar").coreType("PAPER").build());
        controlService.start(1L);
        @SuppressWarnings("unchecked") ArgumentCaptor<List<String>> command = ArgumentCaptor.forClass(List.class);
        verify(processService, timeout(3000)).start(eq(1L), any(), command.capture(), any(), any(), any());
        assertTrue(command.getValue().contains("--nojline"));
        assertTrue(command.getValue().indexOf("@" + instanceDirectory.resolve("minehub-jvm.args")) < command.getValue().indexOf("-jar"));
    }

    /** 验证 Forge 控制台参数位于 Java 启动参数中 */
    @Test
    void addsForgeConsoleOption() throws Exception {
        Path forge = Files.createDirectories(instanceDirectory.resolve("libraries/net/minecraftforge/forge/1.21.4-54.1.22"));
        String argsName = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).startsWith("windows") ? "win_args.txt" : "unix_args.txt";
        Path forgeArgs = Files.writeString(forge.resolve(argsName), "");
        Files.writeString(instanceDirectory.resolve("user_jvm_args.txt"), "");
        when(coreService.requireCore(2L)).thenReturn(CoreEntity.builder().id(2L).fileName("paper.jar")
                .coreType("FORGE").version("1.21.4").build());
        controlService.start(1L);
        @SuppressWarnings("unchecked") ArgumentCaptor<List<String>> command = ArgumentCaptor.forClass(List.class);
        verify(processService, timeout(3000)).start(eq(1L), any(), command.capture(), any(), any(), any());
        assertTrue(command.getValue().indexOf("-Dterminal.jline=false") < command.getValue().indexOf("@" + forgeArgs));
        assertTrue(command.getValue().contains("@" + instanceDirectory.resolve("user_jvm_args.txt")));
        assertFalse(command.getValue().contains("-jar"));
    }

    /** 验证 Forge 依赖尚未安装时拒绝使用错误的启动方式 */
    @Test
    void rejectsForgeWithoutInstalledArguments() {
        when(coreService.requireCore(2L)).thenReturn(CoreEntity.builder().id(2L).fileName("paper.jar")
                .coreType("FORGE").version("1.21.4").build());
        assertEquals(ResultCode.CONFLICT.getCode(), assertThrows(BusinessException.class, () -> controlService.start(1L)).getCode());
        verifyNoInteractions(processService);
    }

    /** 验证运行标记存在时阻止启动, 重启和删除 */
    @Test
    void rejectsActionsWhileRunMarkerExists() throws Exception {
        InstanceRunFiles files = new InstanceRunFiles();
        Path run = files.create(dataDirectory, 1L);
        files.claimActive(dataDirectory, 1L, run.getFileName().toString());

        assertEquals(ResultCode.CONFLICT.getCode(), assertThrows(BusinessException.class, () -> controlService.start(1L)).getCode());
        assertEquals(ResultCode.CONFLICT.getCode(), assertThrows(BusinessException.class, () -> controlService.restart(1L)).getCode());
        assertEquals(ResultCode.CONFLICT.getCode(), assertThrows(BusinessException.class, () -> instanceService.delete(1L)).getCode());
        assertEquals(InstanceState.STOPPED, stateService.getState(1L));
        verify(instanceMapper, never()).deleteById(anyLong());
        verify(processService, never()).start(anyLong(), any(), anyList(), any(), any(), any());
    }

    /** 验证停止运行中的实例后回到已停止 */
    @Test
    void stopsRunningInstance() throws Exception {
        stateService.markStarting(1L);
        stateService.markRunning(1L);
        when(processService.stop(1L)).thenReturn(false);

        controlService.stop(1L);

        awaitState(InstanceState.STOPPED);
    }

    /** 验证异常状态下仍有进程运行时拒绝删除 */
    @Test
    void rejectsDeletionWhileErrorProcessIsAlive() {
        stateService.markStarting(1L);
        stateService.markError(1L);
        when(processService.isRunning(1L)).thenReturn(true);

        BusinessException exception = assertThrows(BusinessException.class, () -> instanceService.delete(1L));
        assertEquals(ResultCode.CONFLICT.getCode(), exception.getCode());
        verify(instanceMapper, never()).deleteById(anyLong());
        assertTrue(Files.exists(instanceDirectory));
    }

    /** 验证启动准备期间删除等待状态变更并拒绝删除 */
    @Test
    void preventsDeletionDuringStartPreparation() throws Exception {
        CountDownLatch preparing = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        when(configFiles.readEula(instanceDirectory)).thenAnswer(invocation -> {
            preparing.countDown();
            assertTrue(proceed.await(3, TimeUnit.SECONDS));
            return true;
        });

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = executor.submit(() -> controlService.start(1L));
            assertTrue(preparing.await(3, TimeUnit.SECONDS));
            var deletion = executor.submit(() -> assertThrows(BusinessException.class, () -> instanceService.delete(1L)));
            proceed.countDown();
            start.get(3, TimeUnit.SECONDS);
            assertEquals(ResultCode.CONFLICT.getCode(), deletion.get(3, TimeUnit.SECONDS).getCode());
            verify(instanceMapper, never()).deleteById(anyLong());
        }
    }

    /** 验证未运行时拒绝发送命令, 运行中转发去除首尾空白的命令 */
    @Test
    void sendsCommandOnlyWhenRunning() throws Exception {
        BusinessException exception = assertThrows(BusinessException.class, () -> controlService.sendCommand(1L, "list"));
        assertEquals(ResultCode.CONFLICT.getCode(), exception.getCode());

        stateService.markStarting(1L);
        stateService.markRunning(1L);
        controlService.sendCommand(1L, " list ");

        verify(processService).sendCommand(1L, "list");
    }

    /** 捕获编排服务传给进程服务的输出和退出回调 */
    @SuppressWarnings("unchecked")
    private CapturedCallbacks captureStart() throws Exception {
        ArgumentCaptor<Consumer<String>> output = ArgumentCaptor.forClass(Consumer.class);
        ArgumentCaptor<Consumer<String>> notice = ArgumentCaptor.forClass(Consumer.class);
        ArgumentCaptor<IntConsumer> exit = ArgumentCaptor.forClass(IntConsumer.class);
        verify(processService, timeout(3000)).start(eq(1L), any(), anyList(), output.capture(), notice.capture(), exit.capture());
        return new CapturedCallbacks(output.getValue(), notice.getValue(), exit.getValue());
    }

    /**
     * 等待实例进入目标状态
     *
     * @param expected 目标状态
     */
    private void awaitState(InstanceState expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (stateService.getState(1L) == expected) return;
            Thread.sleep(20);
        }
        assertEquals(expected, stateService.getState(1L));
    }

    /**
     * 保存进程服务收到的回调
     *
     * @param output 标准输出回调
     * @param notice 日志提示回调
     * @param exit   进程退出回调
     */
    private record CapturedCallbacks(Consumer<String> output, Consumer<String> notice, IntConsumer exit) {}
}
