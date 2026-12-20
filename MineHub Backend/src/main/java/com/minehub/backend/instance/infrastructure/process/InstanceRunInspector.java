package com.minehub.backend.instance.infrastructure.process;

import com.minehub.backend.instance.infrastructure.process.model.RunInspection;
import com.minehub.backend.instance.infrastructure.enums.RunInspectionStatus;

import com.minehub.backend.instance.infrastructure.process.model.RunInformation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 联合操作系统和 Agent 信息检查已有实例进程
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class InstanceRunInspector {

    private final InstanceRunFiles runFiles;

    /**
     * 检查进程身份并在认证成功后返回连接
     *
     * @param root           数据根目录
     * @param id             实例 ID
     * @param runId          运行标识
     * @param output         输出字节回调
     * @param overflow       输出丢失回调
     * @param disconnected   非主动断开回调
     * @return               检查结果和已认证连接
     */
    public RunInspection inspect(Path root, Long id, String runId, Consumer<byte[]> output, Runnable overflow, Runnable disconnected) {
        RunInformation information;
        try { information = runFiles.readInformation(root, id, runId); }
        catch (IOException | RuntimeException exception) { return new RunInspection(RunInspectionStatus.IDENTITY_UNCONFIRMED, null); }

        ProcessStatus processStatus = checkProcess(information);
        if (processStatus != ProcessStatus.MATCHED) return new RunInspection(processStatus.status, null);

        byte[] credential;
        try { credential = runFiles.readCredential(root, id, runId); }
        catch (IOException | RuntimeException exception) { return new RunInspection(RunInspectionStatus.IDENTITY_UNCONFIRMED, null); }

        try {
            AgentConnection connection = AgentConnection.connect(information, credential, output, overflow, disconnected);
            ProcessStatus rechecked = checkProcess(information);
            if (rechecked != ProcessStatus.MATCHED) {
                connection.close();
                return new RunInspection(rechecked.status, null);
            }
            return new RunInspection(RunInspectionStatus.CONNECTED, connection);
        } catch (AgentConnection.IdentityMismatchException exception) {
            return new RunInspection(RunInspectionStatus.IDENTITY_UNCONFIRMED, null);
        } catch (IOException exception) {
            ProcessStatus rechecked = checkProcess(information);
            return new RunInspection(rechecked == ProcessStatus.MATCHED ? RunInspectionStatus.CONNECTION_ERROR : rechecked.status, null);
        }
    }

    /**
     * 核对 PID 和进程启动时间
     *
     * @param information 保存的运行信息
     * @return            操作系统进程检查结果
     */
    private ProcessStatus checkProcess(RunInformation information) {
        try {
            Optional<ProcessHandle> candidate = ProcessHandle.of(information.pid());
            if (candidate.isEmpty() || !candidate.get().isAlive()) {
                try (var processes = ProcessHandle.allProcesses()) {
                    if (processes.anyMatch(process -> process.pid() == information.pid())) return ProcessStatus.IDENTITY_UNCONFIRMED;
                }
                return ProcessStatus.STOPPED;
            }
            Optional<java.time.Instant> start = candidate.get().info().startInstant();
            if (start.isEmpty() || !start.get().equals(information.start())) return ProcessStatus.IDENTITY_UNCONFIRMED;
            return ProcessStatus.MATCHED;
        } catch (SecurityException | IllegalArgumentException exception) {
            return ProcessStatus.IDENTITY_UNCONFIRMED;
        }
    }
    /**
     * 保存操作系统进程检查结果
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    @RequiredArgsConstructor
    private enum ProcessStatus {
        MATCHED(null), STOPPED(RunInspectionStatus.STOPPED), IDENTITY_UNCONFIRMED(RunInspectionStatus.IDENTITY_UNCONFIRMED);

        private final RunInspectionStatus status;
    }
}
