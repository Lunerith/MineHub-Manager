package com.minehub.backend.instance.application.service;

import static com.minehub.agent.protocol.AgentProtocol.READY_MARK;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.application.assembler.InstanceAssembler;
import com.minehub.backend.instance.application.model.InstanceLaunchCommand;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.AgentConnectionPendingException;
import com.minehub.backend.instance.interfaces.vo.InstanceVO;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 编排实例状态, 日志和进程, 提供启停, 重启和命令发送
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceControlService {

    private static final long START_TIMEOUT_SECONDS = 120;       // 等待服务端就绪的最长时间

    private final InstanceLaunchCommandFactory commandFactory;       // 启动条件与参数
    private final InstanceMapper instanceMapper;                  // 实例数据访问
    private final InstanceOperationLocks operationLocks;    // 实例操作协调
    private final InstanceRunProtection runProtection;            // 运行标记保护
    private final InstanceStateService stateService;              // 实例状态流转
    private final InstanceLogService logService;                  // 实例日志缓存
    private final AgentSessionService processService;             // 实例进程操作
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();  // 异步启停任务

    /**
     * 异步启动实例, 服务端输出 Done 后标记运行中
     *
     * @param id           实例 ID
     * @return             受理后的实例信息
     * @throws IOException 实例文件读取失败
     */
    public InstanceVO start(Long id) throws IOException {
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            InstanceEntity instance = requireInstance(id);
            InstanceLaunchCommand command = commandFactory.prepare(instance);
            runProtection.requireInactive(id);
            stateService.markStarting(id);
            logService.remove(id);
            executor.submit(() -> launch(instance, command));
            return InstanceAssembler.toVO(instance, stateService.getState(id));
        }
    }

    /**
     * 异步停止实例, 最终状态由进程退出回调更新
     *
     * @param id 实例 ID
     * @return   受理后的实例信息
     */
    public InstanceVO stop(Long id) {
        InstanceEntity instance = requireInstance(id);
        stateService.markStopping(id);
        executor.submit(() -> halt(id));
        return InstanceAssembler.toVO(instance, stateService.getState(id));
    }

    /**
     * 异步重启实例, 未运行时直接启动
     *
     * @param id           实例 ID
     * @return             受理后的实例信息
     * @throws IOException 实例文件读取失败
     */
    public InstanceVO restart(Long id) throws IOException {
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            InstanceEntity instance = requireInstance(id);
            InstanceLaunchCommand command = commandFactory.prepare(instance);
            InstanceState state = stateService.getState(id);
            if (state == InstanceState.STOPPED || state == InstanceState.ERROR) {
                runProtection.requireInactive(id);
                stateService.markStarting(id);
                logService.remove(id);
                executor.submit(() -> launch(instance, command));
            } else {
                stateService.markStopping(id);
                executor.submit(() -> stopThenLaunch(instance, command));
            }
            return InstanceAssembler.toVO(instance, stateService.getState(id));
        }
    }

    /**
     * 向运行中的实例发送命令
     *
     * @param id      实例 ID
     * @param command 命令内容
     */
    public void sendCommand(Long id, String command) {
        requireInstance(id);
        if (stateService.getState(id) != InstanceState.RUNNING) {
            throw new BusinessException(ResultCode.CONFLICT, "实例未运行, 无法发送命令");
        }

        String value = command.trim();
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "命令不能包含换行");
        }
        try { processService.sendCommand(id, value); }
        catch (IOException exception) { throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "命令发送失败"); }
    }

    /** 应用关闭时停止异步任务 */
    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    /**
     * 启动进程并等待服务端就绪
     *
     * @param instance 实例记录
     * @param command  实例目录和启动命令
     */
    private void launch(InstanceEntity instance, InstanceLaunchCommand command) {
        Long id = instance.getId();
        CompletableFuture<Boolean> ready = new CompletableFuture<>();
        try {
            boolean alreadyReady = processService.start(id, command.directory(), command.command(),
                    line -> {
                        logService.append(id, line);
                        if (line.contains(READY_MARK)) ready.complete(true);
                    },
                    notice -> logService.setNotice(id, notice),
                    code -> {
                        if (!ready.isDone()) ready.complete(false);
                        handleExit(id);
                    });

            if (alreadyReady) ready.complete(true);

            if (ready.get(START_TIMEOUT_SECONDS, TimeUnit.SECONDS)) markRunning(id);
            else log.warn("实例在启动完成前退出, 实例 ID: {}", id);
        } catch (ExecutionException exception) {
            log.warn("实例启动任务执行失败, 实例 ID: {}", id, exception);
            markError(id);
        } catch (TimeoutException exception) {
            log.warn("等待实例启动完成超时, 实例 ID: {}", id);
            processService.stop(id);
            markError(id);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            markError(id);
        } catch (AgentConnectionPendingException exception) {
            log.warn("实例 Agent 首次连接超时, 等待重新连接, 实例 ID: {}", id);
        } catch (IOException | RuntimeException exception) {
            log.warn("实例启动失败, 实例 ID: {}", id, exception);
            markError(id);
        }
    }

    /**
     * 停止进程并同步最终状态
     *
     * @param id 实例 ID
     */
    private void halt(Long id) {
        boolean alive = processService.stop(id);
        if (alive) {
            log.warn("实例进程未能停止, 实例 ID: {}", id);
            if (stateService.getState(id) == InstanceState.STOPPING) stateService.markError(id);
            return;
        }
        if (stateService.getState(id) == InstanceState.STOPPING) stateService.markStopped(id);
    }

    /**
     * 停止进程后重新启动实例
     *
     * @param instance 实例记录
     * @param command  实例目录和启动命令
     */
    private void stopThenLaunch(InstanceEntity instance, InstanceLaunchCommand command) {
        Long id = instance.getId();
        boolean alive = processService.stop(id);
        if (alive) {
            log.warn("实例重启失败, 原进程未能停止, 实例 ID: {}", id);
            if (stateService.getState(id) == InstanceState.STOPPING) stateService.markError(id);
            return;
        }
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            try {
                if (stateService.getState(id) == InstanceState.STOPPING) stateService.markStopped(id);
                stateService.markStarting(id);
                logService.remove(id);
            } catch (BusinessException exception) {
                log.warn("实例重启失败, 实例 ID: {}", id, exception);
                return;
            }
        }
        launch(instance, command);
    }

    /**
     * 根据退出前的状态更新实例状态
     *
     * @param id 实例 ID
     */
    private void handleExit(Long id) {
        // 停止中的最终状态由停止任务更新, 避免重启期间被删除
        stateService.markExited(id, false);
    }

    /**
     * 标记实例运行中, 保存进程在就绪后立即退出时的结果
     *
     * @param id 实例 ID
     */
    private void markRunning(Long id) {
        try { stateService.markRunning(id); }
        catch (BusinessException exception) {
            log.warn("实例状态更新失败, 实例 ID: {}, 当前状态: {}", id, stateService.getState(id).getCode());
        }
    }

    /**
     * 启动失败时标记异常状态
     *
     * @param id 实例 ID
     */
    private void markError(Long id) {
        synchronized (stateService) {
            if (stateService.getState(id) != InstanceState.STARTING) return;
            try { stateService.markError(id); }
            catch (BusinessException exception) { log.warn("实例异常状态更新失败, 实例 ID: {}", id, exception); }
        }
    }

    /**
     * 获取实例记录并统一处理不存在的情况
     *
     * @param id 实例 ID
     * @return   实例记录
     */
    private InstanceEntity requireInstance(Long id) {
        InstanceEntity entity = instanceMapper.selectById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "实例不存在");
        return entity;
    }

}
