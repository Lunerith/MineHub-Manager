package com.minehub.backend.instance.application.service;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维护实例运行状态并校验状态流转
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceStateService {


    private static final String INSTANCE_TOPIC = "instances";     // 状态变更广播主题
    private static final String STATE_EVENT = "instance-state";   // 状态变更消息类型

    private final MessageService messageService;                  // 状态变更推送
    private final Map<Long, InstanceState> states = new ConcurrentHashMap<>();  // 当前运行状态, 未登记视为已停止

    /**
     * 登记新实例的初始状态
     *
     * @param instanceId 实例 ID
     */
    public synchronized void initialize(Long instanceId) {
        states.putIfAbsent(instanceId, InstanceState.STOPPED);
    }

    /**
     * 获取实例状态, 未登记的实例视为已停止
     *
     * @param instanceId 实例 ID
     */
    public InstanceState getState(Long instanceId) {
        return states.getOrDefault(instanceId, InstanceState.STOPPED);
    }

    /**
     * 批量获取实例状态
     *
     * @param instanceIds 实例 ID 集合
     */
    public Map<Long, InstanceState> getStates(Collection<Long> instanceIds) {
        Map<Long, InstanceState> result = new HashMap<>();
        instanceIds.forEach(instanceId -> result.put(instanceId, getState(instanceId)));
        return result;
    }

    /**
     * 标记实例启动中
     *
     * @param instanceId 实例 ID
     */
    public void markStarting(Long instanceId) { transition(instanceId, InstanceState.STARTING); }

    /**
     * 标记实例运行中
     *
     * @param instanceId 实例 ID
     */
    public void markRunning(Long instanceId) { transition(instanceId, InstanceState.RUNNING); }

    /**
     * 标记实例停止中
     *
     * @param instanceId 实例 ID
     */
    public void markStopping(Long instanceId) { transition(instanceId, InstanceState.STOPPING); }

    /**
     * 标记实例已停止
     *
     * @param instanceId 实例 ID
     */
    public void markStopped(Long instanceId) { transition(instanceId, InstanceState.STOPPED); }

    /**
     * 标记实例异常退出
     *
     * @param instanceId 实例 ID
     */
    public void markError(Long instanceId) { transition(instanceId, InstanceState.ERROR); }

    /**
     * 清理实例状态
     *
     * @param instanceId 实例 ID
     */
    public synchronized void remove(Long instanceId) {
        states.remove(instanceId);
    }

    /**
     * 校验状态流转并更新, 成功后广播变更
     *
     * @param instanceId 实例 ID
     * @param target     目标状态
     */
    private synchronized void transition(Long instanceId, InstanceState target) {
        InstanceState current = getState(instanceId);
        if (!current.canTransitionTo(target)) {
            throw new BusinessException(ResultCode.CONFLICT, "实例当前状态为 " + current.getCode() + ", 不允许该操作");
        }

        states.put(instanceId, target);
        log.info("实例状态变更成功, 实例 ID: {}, 原状态: {}, 新状态: {}", instanceId, current.getCode(), target.getCode());
        try { messageService.sendToTopic(INSTANCE_TOPIC, STATE_EVENT, Map.of("id", instanceId, "state", target.getCode())); }
        catch (RuntimeException exception) { log.warn("实例状态推送失败, 实例 ID: {}", instanceId, exception); }
    }
}
