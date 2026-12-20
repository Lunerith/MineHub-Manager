package com.minehub.backend;

import com.minehub.backend.instance.infrastructure.process.model.AgentRecovery;
import com.minehub.backend.instance.infrastructure.process.model.RunInformation;
import com.minehub.backend.instance.infrastructure.enums.RunInspectionStatus;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceRecoveryService;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.process.InstanceRunInspector;
import com.minehub.backend.instance.infrastructure.process.InstanceLogFollower;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 验证后端启动时的运行标记检查和保护状态
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceRecoveryServiceTests {

    @TempDir
    Path root;

    private final InstanceMapper mapper = mock(InstanceMapper.class);
    private final InstanceRunFiles files = new InstanceRunFiles();
    private final AgentSessionService sessions = mock(AgentSessionService.class);
    private final InstanceLogFollower follower = mock(InstanceLogFollower.class);
    private final InstanceStateService states = new InstanceStateService(mock(MessageService.class));

    /** 验证原进程已退出时清除匹配的运行标记 */
    @Test
    void clearsMarkerOnlyAfterStoppedResult() throws Exception {
        String runId = createActive();
        when(sessions.recover(eq(1L), eq(runId), any(), any()))
                .thenReturn(new AgentRecovery(RunInspectionStatus.STOPPED, false));
        recover();
        assertEquals(InstanceState.STOPPED, states.getState(1L));
        assertTrue(files.readActive(root, 1L).isEmpty());
    }

    /** 验证连接失败时保留运行标记并显示连接异常 */
    @Test
    void preservesMarkerOnConnectionFailure() throws Exception {
        String runId = createActive();
        when(sessions.recover(eq(1L), eq(runId), any(), any()))
                .thenReturn(new AgentRecovery(RunInspectionStatus.CONNECTION_ERROR, false));
        recover();
        assertEquals(InstanceState.CONNECTION_ERROR, states.getState(1L));
        assertEquals(runId, files.readActive(root, 1L).orElseThrow());
    }

    /** 验证身份不匹配时保留运行标记 */
    @Test
    void preservesMarkerWhenIdentityUnconfirmed() throws Exception {
        String runId = createActive();
        when(sessions.recover(eq(1L), eq(runId), any(), any()))
                .thenReturn(new AgentRecovery(RunInspectionStatus.IDENTITY_UNCONFIRMED, false));
        recover();
        assertEquals(InstanceState.IDENTITY_UNCONFIRMED, states.getState(1L));
        assertEquals(runId, files.readActive(root, 1L).orElseThrow());
    }

    /** 验证身份匹配并恢复会话时登记服务端就绪状态 */
    @Test
    void restoresAuthenticatedRun() throws Exception {
        String runId = createActive();
        when(sessions.recover(eq(1L), eq(runId), any(), any()))
                .thenReturn(new AgentRecovery(RunInspectionStatus.CONNECTED, true));
        when(sessions.isRunning(1L)).thenReturn(true);
        when(sessions.isConnected(1L)).thenReturn(true);
        recover();
        assertEquals(InstanceState.RUNNING, states.getState(1L));
        assertEquals(runId, files.readActive(root, 1L).orElseThrow());
        verify(follower).start(1L, runId);
    }

    /** 验证损坏的运行标记不能当作实例已停止 */
    @Test
    void protectsCorruptMarker() throws Exception {
        String runId = createActive();
        Path run = root.resolve("instances/1/.minehub/runs").resolve(runId);
        Files.writeString(run.getParent().getParent().resolve("active"), "broken");
        recover();
        assertEquals(InstanceState.IDENTITY_UNCONFIRMED, states.getState(1L));
        verifyNoInteractions(sessions);
    }

    /** 验证用户确认后可解除缺少进程信息的保护 */
    @Test
    void confirmsStoppedWhenInformationWasNeverPublished() throws Exception {
        String runId = createActive();
        when(mapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());
        states.markRecovery(1L, InstanceState.IDENTITY_UNCONFIRMED);
        new InstanceRecoveryService(mapper, new MineHubProperties(root), new InstanceOperationLocks(), states, files, sessions, follower)
                .confirmStopped(1L);
        assertTrue(files.readActive(root, 1L).isEmpty());
        assertEquals(InstanceState.STOPPED, states.getState(1L));
        assertTrue(Files.exists(root.resolve("instances/1/.minehub/runs").resolve(runId).resolve("closed")));
    }

    /** 验证记录中的进程仍存活时不能解除保护 */
    @Test
    void rejectsConfirmationWhileRecordedProcessIsAlive() throws Exception {
        String runId = createActive();
        var current = ProcessHandle.current();
        files.writeInformation(root, 1L, new RunInformation(runId, current.pid(),
                current.info().startInstant().orElseThrow(), 12345));
        when(mapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());
        states.markRecovery(1L, InstanceState.IDENTITY_UNCONFIRMED);
        var recovery = new InstanceRecoveryService(mapper, new MineHubProperties(root), new InstanceOperationLocks(), states, files, sessions, follower);
        assertThrows(com.minehub.backend.common.infrastructure.exception.BusinessException.class, () -> recovery.confirmStopped(1L));
        assertEquals(runId, files.readActive(root, 1L).orElseThrow());
        assertEquals(InstanceState.IDENTITY_UNCONFIRMED, states.getState(1L));
    }

    /** 创建受保护的运行标记 */
    private String createActive() throws Exception {
        Path directory = files.create(root, 1L);
        String runId = directory.getFileName().toString();
        files.claimActive(root, 1L, runId);
        return runId;
    }

    /** 执行一次后端启动检查 */
    private void recover() {
        when(mapper.selectList(null)).thenReturn(List.of(InstanceEntity.builder().id(1L).build()));
        new InstanceRecoveryService(mapper, new MineHubProperties(root), new InstanceOperationLocks(), states, files, sessions, follower).run(null);
    }
}
