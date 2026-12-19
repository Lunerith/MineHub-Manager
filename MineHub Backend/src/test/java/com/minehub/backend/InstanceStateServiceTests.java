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
