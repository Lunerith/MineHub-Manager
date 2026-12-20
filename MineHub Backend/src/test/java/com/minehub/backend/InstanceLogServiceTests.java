package com.minehub.backend;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 验证实例日志的内存保留和实时推送
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceLogServiceTests {

    private final MessageService messageService = mock(MessageService.class);
    private final InstanceMapper instanceMapper = mock(InstanceMapper.class);
    private final InstanceLogService logService = new InstanceLogService(messageService, instanceMapper);

    /** 验证只保留最近 500 行并按写入顺序返回 */
    @Test
    void keepsLatestLines() {
        when(instanceMapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());

        for (int index = 0; index < 600; index++) logService.append(1L, "line-" + index);

        List<String> lines = logService.getLogs(1L).lines();
        assertEquals(InstanceConstants.LOG_HISTORY_LIMIT, lines.size());
        assertEquals("line-100", lines.getFirst());
        assertEquals("line-599", lines.getLast());
        verify(messageService, times(600)).sendToTopic(eq("instances/1/logs"), eq("instance-log"), any());
    }

    /** 验证推送失败时仍保留日志且后续日志可以继续写入 */
    @Test
    void keepsLogsWhenPushFails() {
        when(instanceMapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).build());
        doThrow(new IllegalStateException("push failed")).when(messageService).sendToTopic(anyString(), anyString(), any());
        assertDoesNotThrow(() -> logService.append(1L, "first"));
        assertDoesNotThrow(() -> logService.append(1L, "second"));
        assertEquals(List.of("first", "second"), logService.getLogs(1L).lines());
    }

    /** 验证实例不存在时查询历史返回 404 */
    @Test
    void rejectsUnknownInstance() {
        BusinessException exception = assertThrows(BusinessException.class, () -> logService.getLogs(2L));
        assertEquals(ResultCode.NOT_FOUND.getCode(), exception.getCode());
    }

    /** 验证清理后不再保留历史 */
    @Test
    void removesHistory() {
        when(instanceMapper.selectById(3L)).thenReturn(InstanceEntity.builder().id(3L).build());

        logService.append(3L, "line");
        logService.remove(3L);

        assertTrue(logService.getLogs(3L).lines().isEmpty());
    }

    /** 验证连续性提示不会被历史滚动或临时等待提示覆盖 */
    @Test
    void retainsContinuityNoticeAcrossHistoryAndWaiting() {
        when(instanceMapper.selectById(4L)).thenReturn(InstanceEntity.builder().id(4L).build());
        logService.setNotice(4L, "日志可能不连续");
        logService.setWaiting(4L, "等待日志");
        for (int index = 0; index < 600; index++) logService.append(4L, "line-" + index);
        assertEquals("日志可能不连续", logService.getLogs(4L).notice());
        logService.clearWaiting(4L, "等待日志");
        assertEquals("日志可能不连续", logService.getLogs(4L).notice());
        logService.remove(4L);
        assertNull(logService.getLogs(4L).notice());
    }
}
