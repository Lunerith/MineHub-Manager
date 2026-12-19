package com.minehub.backend.instance.application.service;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.instance.application.assembler.InstanceAssembler;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.InstanceProcessService;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.instance.interfaces.vo.InstanceVO;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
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
    private static final String START_COMPLETE_MARK = "Done (";  // 服务端就绪的日志标记

    private final InstanceMapper instanceMapper;                  // 实例数据访问
    private final CoreService coreService;                        // 核心记录校验
    private final JavaRuntimeMapper runtimeMapper;                // Java 运行环境数据访问
    private final JavaRuntimeInstaller installer;                 // Java 运行环境校验
    private final InstanceConfigFiles configFiles;                // 实例配置读取
    private final MineHubProperties mineHubProperties;            // 项目配置
    private final InstanceOperationLocks operationLocks;    // 实例操作协调
    private final InstanceStateService stateService;              // 实例状态流转
    private final InstanceLogService logService;                  // 实例日志缓存
    private final InstanceProcessService processService;          // 实例进程操作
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
            InstanceEntity instance = requireInstance(id);
            LaunchCommand command = prepare(instance);
            stateService.markStarting(id);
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
            InstanceEntity instance = requireInstance(id);
            LaunchCommand command = prepare(instance);
            InstanceState state = stateService.getState(id);
            if (state == InstanceState.STOPPED || state == InstanceState.ERROR) {
                stateService.markStarting(id);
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
    private void launch(InstanceEntity instance, LaunchCommand command) {
        Long id = instance.getId();
        CompletableFuture<Boolean> ready = new CompletableFuture<>();
        try {
            processService.start(id, command.directory(), command.command(),
                    line -> {
                        logService.append(id, line);
                        if (line.contains(START_COMPLETE_MARK)) ready.complete(true);
                    },
                    code -> {
                        if (!ready.isDone()) ready.complete(false);
                        handleExit(id);
                    });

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
    private void stopThenLaunch(InstanceEntity instance, LaunchCommand command) {
        Long id = instance.getId();
        boolean alive = processService.stop(id);
        if (alive) {
            log.warn("实例进程未能停止, 实例 ID: {}", id);
            if (stateService.getState(id) == InstanceState.STOPPING) stateService.markError(id);
            return;
        }
        synchronized (operationLocks.forInstance(id)) {
            try {
                if (stateService.getState(id) == InstanceState.STOPPING) stateService.markStopped(id);
                stateService.markStarting(id);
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
        synchronized (stateService) {
            try {
                InstanceState state = stateService.getState(id);
                // 停止中的最终状态由停止任务更新, 避免重启期间被删除
                switch (state) {
                    case STARTING, RUNNING -> stateService.markError(id);
                    default -> { }
                }
            } catch (BusinessException exception) {
                log.warn("实例退出后状态更新失败, 实例 ID: {}", id, exception);
            }
        }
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
     * 校验启动条件并构建启动命令
     *
     * @param instance 实例记录
     * @return         实例目录和启动命令
     * @throws IOException 实例文件读取失败
     */
    private LaunchCommand prepare(InstanceEntity instance) throws IOException {
        Path root = mineHubProperties.getDataDirectory();
        CoreEntity core = coreService.requireCore(instance.getCoreId());
        JavaRuntimeEntity runtime = runtimeMapper.selectById(instance.getJavaId());
        if (runtime == null) throw new BusinessException(ResultCode.NOT_FOUND, "Java 运行环境不存在");
        installer.resolveDirectory(root, runtime.getJavaPath(), runtime.getMajorVersion());

        Path directory = configFiles.resolveDirectory(root, instance.getId());
        if (!Files.isRegularFile(directory.resolve(core.getFileName()), LinkOption.NOFOLLOW_LINKS)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "实例核心文件不存在");
        }
        if (!configFiles.readEula(directory)) throw new BusinessException(ResultCode.CONFLICT, "请先同意 EULA");

        // Java 可执行文件路径由运行环境记录固定, 前面已校验目录与文件存在
        Path java = root.resolve(runtime.getJavaPath());
        return new LaunchCommand(directory, List.of(java.toString(), "-jar", core.getFileName(), "nogui"));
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

    /**
     * 保存启动实例所需的目录和命令
     *
     * @param directory 实例目录
     * @param command   启动命令
     */
    private record LaunchCommand(Path directory, List<String> command) {}
}
