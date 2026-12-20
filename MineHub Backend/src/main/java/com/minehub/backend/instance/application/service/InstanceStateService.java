package com.minehub.backend.instance.application.service;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.application.port.InstanceProcessEvents;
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
public class InstanceStateService implements InstanceProcessEvents {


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
     * 根据退出前状态登记进程退出, 停止任务可选择保留最终状态处理权
     *
     * @param instanceId       实例 ID
     * @param completeStopping 是否由本次退出完成停止状态
     */
    public synchronized void markExited(Long instanceId, boolean completeStopping) {
        InstanceState current = getState(instanceId);
        switch (current) {
            case STARTING, RUNNING, CONNECTION_ERROR -> update(instanceId, current, InstanceState.ERROR);
            case STOPPING -> {
                if (completeStopping) update(instanceId, current, InstanceState.STOPPED);
            }
            default -> { }
        }
    }

    /**
     * 连接中断且进程仍存在时保留连接异常状态
     *
     * @param instanceId 实例 ID
     */
    @Override
    public synchronized void markConnectionError(Long instanceId) {
        InstanceState current = getState(instanceId);
        if (current == InstanceState.STARTING || current == InstanceState.RUNNING || current == InstanceState.STOPPING) {
            update(instanceId, current, InstanceState.CONNECTION_ERROR);
        }
    }

    /**
     * 认证重连后恢复实例运行状态
     *
     * @param instanceId 实例 ID
     * @param ready      服务端是否已就绪
     */
    @Override
    public synchronized void restoreConnection(Long instanceId, boolean ready) {
        if (getState(instanceId) == InstanceState.CONNECTION_ERROR) {
            update(instanceId, InstanceState.CONNECTION_ERROR, ready ? InstanceState.RUNNING : InstanceState.STARTING);
        }
    }

    /**
     * 在启动状态下接收服务端就绪标记
     *
     * @param instanceId 实例 ID
     */
    @Override
    public synchronized void markReady(Long instanceId) {
        if (getState(instanceId) == InstanceState.STARTING) update(instanceId, InstanceState.STARTING, InstanceState.RUNNING);
    }

    /**
     * 判断实例是否正在停止
     *
     * @param instanceId 实例 ID
     */
    @Override
    public boolean isStopping(Long instanceId) { return getState(instanceId) == InstanceState.STOPPING; }

    /**
     * 判断实例是否处于连接异常状态
     *
     * @param instanceId 实例 ID
     */
    @Override
    public boolean isConnectionError(Long instanceId) { return getState(instanceId) == InstanceState.CONNECTION_ERROR; }

    /**
     * 运行身份无法确认时保留保护状态
     *
     * @param instanceId 实例 ID
     */
    @Override
    public synchronized void markIdentityUnconfirmed(Long instanceId) {
        InstanceState current = getState(instanceId);
        if (current != InstanceState.STOPPED && current != InstanceState.IDENTITY_UNCONFIRMED) {
            update(instanceId, current, InstanceState.IDENTITY_UNCONFIRMED);
        }
    }

    /**
     * 登记已认证恢复连接的服务端就绪状态
     *
     * @param instanceId 实例 ID
     * @param ready      是否已捕获启动完成标记
     */
    public synchronized void restoreConnected(Long instanceId, boolean ready) {
        if (getState(instanceId) != InstanceState.STOPPED) return;
        update(instanceId, InstanceState.STOPPED, ready ? InstanceState.RUNNING : InstanceState.STARTING);
    }

    /**
     * 在启动恢复时登记需要保护的实例状态
     *
     * @param instanceId 实例 ID
     * @param state      恢复检查结果
     */
    public synchronized void markRecovery(Long instanceId, InstanceState state) {
        if (state != InstanceState.CONNECTION_ERROR && state != InstanceState.IDENTITY_UNCONFIRMED) {
            throw new IllegalArgumentException("恢复状态无效");
        }
        if (getState(instanceId) != InstanceState.STOPPED) return;
        update(instanceId, InstanceState.STOPPED, state);
    }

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

        update(instanceId, current, target);
    }

    /**
     * 更新实例状态并广播变更
     *
     * @param instanceId 实例 ID
     * @param current    原状态
     * @param target     新状态
     */
    private void update(Long instanceId, InstanceState current, InstanceState target) {
        states.put(instanceId, target);
        log.info("实例状态变更成功, 实例 ID: {}, 原状态: {}, 新状态: {}", instanceId, current.getCode(), target.getCode());
        try { messageService.sendToTopic(INSTANCE_TOPIC, STATE_EVENT, Map.of("id", instanceId, "state", target.getCode())); }
        catch (RuntimeException exception) { log.warn("实例状态推送失败, 实例 ID: {}", instanceId, exception); }
    }
}
