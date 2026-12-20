package com.minehub.backend;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 验证实例状态流转规则和变更推送
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceStateServiceTests {

    private final MessageService messageService = mock(MessageService.class);
    private final InstanceStateService stateService = new InstanceStateService(messageService);

    /** 验证退出状态与停止任务的最终状态处理权 */
    @Test
    void handlesExitWithoutReleasingStoppingEarly() {
        stateService.markStarting(9L);
        stateService.markRunning(9L);
        stateService.markStopping(9L);
        stateService.markExited(9L, false);
        assertEquals(InstanceState.STOPPING, stateService.getState(9L));
        stateService.markExited(9L, true);
        assertEquals(InstanceState.STOPPED, stateService.getState(9L));
        stateService.markStarting(9L);
        stateService.markConnectionError(9L);
        stateService.markExited(9L, true);
        assertEquals(InstanceState.ERROR, stateService.getState(9L));
    }

    /** 验证启动到停止的完整流转和每次变更推送 */
    @Test
    void transitionsThroughLifecycle() {
        assertEquals(InstanceState.STOPPED, stateService.getState(1L));

        stateService.markStarting(1L);
        assertEquals(InstanceState.STARTING, stateService.getState(1L));
        stateService.markRunning(1L);
        assertEquals(InstanceState.RUNNING, stateService.getState(1L));
        stateService.markStopping(1L);
        assertEquals(InstanceState.STOPPING, stateService.getState(1L));
        stateService.markStopped(1L);
        assertEquals(InstanceState.STOPPED, stateService.getState(1L));

        verify(messageService, times(4)).sendToTopic(eq("instances"), eq("instance-state"), any());
    }

    /** 验证推送失败不会中断状态流转 */
    @Test
    void keepsStateWhenPushFails() {
        doThrow(new IllegalStateException("push failed")).when(messageService).sendToTopic(anyString(), anyString(), any());
        assertDoesNotThrow(() -> stateService.markStarting(1L));
        assertEquals(InstanceState.STARTING, stateService.getState(1L));
    }

    /** 验证非法流转返回冲突错误且状态不变 */
    @Test
    void rejectsInvalidTransition() {
        BusinessException exception = assertThrows(BusinessException.class, () -> stateService.markRunning(2L));
        assertEquals(ResultCode.CONFLICT.getCode(), exception.getCode());
        assertEquals(InstanceState.STOPPED, stateService.getState(2L));
        verifyNoInteractions(messageService);
    }

    /** 验证异常状态可以重新启动或复位 */
    @Test
    void recoversFromError() {
        stateService.markStarting(3L);
        stateService.markError(3L);
        assertEquals(InstanceState.ERROR, stateService.getState(3L));

        stateService.markStarting(3L);
        assertEquals(InstanceState.STARTING, stateService.getState(3L));
        stateService.markStopped(3L);
        assertEquals(InstanceState.STOPPED, stateService.getState(3L));
    }

    /** 验证运行中连接中断后不允许按已停止重新启动 */
    @Test
    void protectsConnectionError() {
        stateService.markStarting(7L);
        stateService.markRunning(7L);
        stateService.markConnectionError(7L);
        assertEquals(InstanceState.CONNECTION_ERROR, stateService.getState(7L));
        assertThrows(BusinessException.class, () -> stateService.markStarting(7L));
        assertThrows(BusinessException.class, () -> stateService.markStopping(7L));
    }

    /** 验证仅连接异常状态可由认证重连恢复 */
    @Test
    void restoresAuthenticatedConnection() {
        stateService.markStarting(8L);
        stateService.markConnectionError(8L);
        stateService.restoreConnection(8L, false);
        assertEquals(InstanceState.STARTING, stateService.getState(8L));
        stateService.markConnectionError(8L);
        stateService.restoreConnection(8L, true);
        assertEquals(InstanceState.RUNNING, stateService.getState(8L));
        stateService.markStopping(8L);
        stateService.restoreConnection(8L, true);
        assertEquals(InstanceState.STOPPING, stateService.getState(8L));
    }

    /** 验证创建实例时登记初始状态且不覆盖已有状态 */
    @Test
    void initializesNewInstance() {
        stateService.initialize(6L);
        assertEquals(InstanceState.STOPPED, stateService.getState(6L));

        stateService.markStarting(6L);
        stateService.initialize(6L);
        assertEquals(InstanceState.STARTING, stateService.getState(6L));
        verify(messageService, times(1)).sendToTopic(eq("instances"), eq("instance-state"), any());
    }

    /** 验证批量查询和状态清理 */
    @Test
    void returnsStatesAndRemoves() {
        stateService.markStarting(4L);
        assertEquals(Map.of(4L, InstanceState.STARTING, 5L, InstanceState.STOPPED),
                stateService.getStates(List.of(4L, 5L)));

        stateService.remove(4L);
        assertEquals(InstanceState.STOPPED, stateService.getState(4L));
    }
}
