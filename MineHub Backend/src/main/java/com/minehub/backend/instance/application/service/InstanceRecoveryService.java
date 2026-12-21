package com.minehub.backend.instance.application.service;

import com.minehub.backend.instance.infrastructure.process.model.AgentRecovery;

import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceLogFollower;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * 在后端启动时检查已有运行标记并登记保护状态
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Component
@RequiredArgsConstructor
public class InstanceRecoveryService implements ApplicationRunner {

    private final InstanceMapper instanceMapper;
    private final MineHubProperties properties;
    private final InstanceOperationLocks locks;
    private final InstanceStateService states;
    private final InstanceRunFiles runFiles;
    private final AgentSessionService sessions;
    private final InstanceLogFollower follower;

    /**
     * 检查已登记实例的运行标记
     *
     * @param args 应用启动参数
     */
    @Override
    public void run(ApplicationArguments args) {
        for (InstanceEntity instance : instanceMapper.selectList(null)) {
            synchronized (locks.forInstance(instance.getId())) {
                try { locks.requireAvailable(instance.getId()); }
                catch (BusinessException exception) {
                    states.markRecovery(instance.getId(), InstanceState.IDENTITY_UNCONFIRMED);
                    continue;
                }
                recover(instance.getId());
            }
        }
    }

    /**
     * 检查单个运行标记并恢复已认证的会话
     *
     * @param id 实例 ID
     */
    private void recover(Long id) {
        if (states.getState(id) != InstanceState.STOPPED) return;
        Path root = properties.getDataDirectory();
        try {
            Optional<String> runId = runFiles.readActive(root, id);
            if (runId.isEmpty()) return;
            AgentRecovery result = sessions.recover(id, runId.get(), code -> handleExit(id),
                    () -> handleConnected(id, runId.get()));
            switch (result.status()) {
                case STOPPED -> runFiles.releaseActive(root, id, runId.get());
                case CONNECTION_ERROR -> states.markRecovery(id, InstanceState.CONNECTION_ERROR);
                case IDENTITY_UNCONFIRMED -> states.markRecovery(id, InstanceState.IDENTITY_UNCONFIRMED);
                case CONNECTED -> {
                    states.restoreConnected(id, result.ready());
                    if (!sessions.isRunning(id)) {
                        try { states.markError(id); } catch (BusinessException ignored) { }
                    } else if (!sessions.isConnected(id)) states.markConnectionError(id);
                    else if (sessions.isReady(id) && states.getState(id) == InstanceState.STARTING) {
                        try { states.markRunning(id); } catch (BusinessException ignored) { }
                    }
                    if (sessions.isConnected(id)) follower.start(id, runId.get());
                }
            }
        } catch (IOException | RuntimeException exception) {
            log.warn("实例运行状态检查失败, 实例 ID: {}", id, exception);
            states.markRecovery(id, InstanceState.IDENTITY_UNCONFIRMED);
        }
    }

    /**
     * 首次恢复连接后登记状态并开始跟踪本次日志
     *
     * @param id    实例 ID
     * @param runId 运行标识
     */
    private void handleConnected(Long id, String runId) {
        synchronized (locks.forInstance(id)) {
            if (!sessions.isConnected(id)) return;
            states.restoreConnection(id, sessions.isReady(id));
            follower.start(id, runId);
        }
    }

    /**
     * 恢复会话对应进程退出时更新状态
     *
     * @param id 实例 ID
     */
    private void handleExit(Long id) {
        synchronized (locks.forInstance(id)) {
            follower.stop(id);
            states.markExited(id, true);
        }
    }

    /**
     * 用户确认原进程已退出后解除身份未确认保护
     *
     * @param id 实例 ID
     * @throws IOException 运行标记或进程信息无法安全读取
     */
    public void confirmStopped(Long id) throws IOException {
        synchronized (locks.forInstance(id)) {
            locks.requireAvailable(id);
            if (instanceMapper.selectById(id) == null) throw new BusinessException(ResultCode.NOT_FOUND, "实例不存在");
            synchronized (states) {
                if (states.getState(id) != InstanceState.IDENTITY_UNCONFIRMED || sessions.isRunning(id)) {
                    throw new BusinessException(ResultCode.CONFLICT, "实例不处于可确认的身份未确认状态");
                }
                Path root = properties.getDataDirectory();
                String runId = runFiles.readActive(root, id)
                        .orElseThrow(() -> new BusinessException(ResultCode.CONFLICT, "实例运行标记不存在"));
                var information = runFiles.findInformation(root, id, runId);
                if (information.isPresent() && ProcessHandle.of(information.get().pid()).filter(ProcessHandle::isAlive).isPresent()) {
                    throw new BusinessException(ResultCode.CONFLICT, "运行记录中的进程仍存在, 无法解除保护");
                }
                runFiles.releaseActive(root, id, runId);
                states.markStopped(id);
                log.warn("用户确认实例进程已退出并解除保护, 实例 ID: {}", id);
            }
        }
    }
}
