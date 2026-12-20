package com.minehub.backend.instance.application.service;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import com.minehub.backend.instance.application.port.InstanceLogSink;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.interfaces.vo.InstanceLogVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 在内存中保留实例日志并实时推送新增行
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceLogService implements InstanceLogSink {

    private static final String LOG_EVENT = "instance-log";  // 日志消息类型
    private static final String NOTICE_EVENT = "instance-log-notice";  // 日志提示消息类型

    private final MessageService messageService;             // 实时日志推送
    private final InstanceMapper instanceMapper;             // 实例存在性校验
    private final Map<Long, Deque<String>> logs = new ConcurrentHashMap<>();  // 每个实例的最近日志
    private final Map<Long, String> notices = new ConcurrentHashMap<>();  // 每个实例的日志提示
    private final Map<Long, String> waiting = new ConcurrentHashMap<>();  // 每个实例的临时等待提示

    /**
     * 追加一行日志并推送到对应实例的主题
     *
     * @param instanceId 实例 ID
     * @param line       日志内容
     */
    @Override
    public void append(Long instanceId, String line) {
        if (line == null) return;

        Deque<String> history = logs.computeIfAbsent(instanceId, id -> new ArrayDeque<>());
        synchronized (history) {
            history.addLast(line);
            if (history.size() > InstanceConstants.LOG_HISTORY_LIMIT) history.removeFirst();
        }
        try { messageService.sendToTopic(topic(instanceId), LOG_EVENT, Map.of("id", instanceId, "line", line)); }
        catch (RuntimeException exception) { log.warn("实例日志推送失败, 实例 ID: {}", instanceId, exception); }
    }

    /**
     * 获取实例内存中保留的最近日志
     *
     * @param instanceId 实例 ID
     * @return           日志行, 不存在时为空列表
     */
    public InstanceLogVO getLogs(Long instanceId) {
        requireInstance(instanceId);

        Deque<String> history = logs.get(instanceId);
        if (history == null) return new InstanceLogVO(List.of(), notice(instanceId));
        synchronized (history) {
            return new InstanceLogVO(List.copyOf(history), notice(instanceId));
        }
    }

    /**
     * 保存并推送日志等待或连续性提示
     *
     * @param instanceId 实例 ID
     * @param notice     提示内容
     */
    @Override
    public void setNotice(Long instanceId, String notice) {
        notices.put(instanceId, notice);
        try { messageService.sendToTopic(topic(instanceId), NOTICE_EVENT, Map.of("id", instanceId, "notice", notice)); }
        catch (RuntimeException exception) { log.warn("实例日志提示推送失败, 实例 ID: {}", instanceId, exception); }
    }

    /**
     * 设置临时等待提示, 不覆盖已存在的连续性提示
     *
     * @param instanceId 实例 ID
     * @param notice     等待提示
     */
    @Override
    public void setWaiting(Long instanceId, String notice) {
        waiting.put(instanceId, notice);
        if (notices.containsKey(instanceId)) return;
        try { messageService.sendToTopic(topic(instanceId), NOTICE_EVENT, Map.of("id", instanceId, "notice", notice)); }
        catch (RuntimeException exception) { log.warn("实例日志提示推送失败, 实例 ID: {}", instanceId, exception); }
    }

    /**
     * 清除仍匹配的临时等待提示
     *
     * @param instanceId 实例 ID
     * @param notice     预期的等待提示
     */
    @Override
    public void clearWaiting(Long instanceId, String notice) {
        if (!waiting.remove(instanceId, notice)) return;
        String current = notice(instanceId);
        try { messageService.sendToTopic(topic(instanceId), NOTICE_EVENT, Map.of("id", instanceId, "notice", current == null ? "" : current)); }
        catch (RuntimeException exception) { log.warn("实例日志提示清除失败, 实例 ID: {}", instanceId, exception); }
    }

    /**
     * 清理实例日志
     *
     * @param instanceId 实例 ID
     */
    public void remove(Long instanceId) {
        logs.remove(instanceId);
        notices.remove(instanceId);
        waiting.remove(instanceId);
    }

    /**
     * 拼接实例日志的广播主题
     *
     * @param instanceId 实例 ID
     */
    private String topic(Long instanceId) {
        return "instances/" + instanceId + "/logs";
    }

    /**
     * 获取实例当前的日志提示
     *
     * @param instanceId 实例 ID
     */
    private String notice(Long instanceId) {
        String notice = notices.get(instanceId);
        return notice != null ? notice : waiting.get(instanceId);
    }

    /**
     * 校验实例是否存在
     *
     * @param instanceId 实例 ID
     */
    private void requireInstance(Long instanceId) {
        InstanceEntity entity = instanceMapper.selectById(instanceId);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "实例不存在");
    }
}
