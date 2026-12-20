package com.minehub.backend.instance.infrastructure.process;

import com.minehub.backend.instance.infrastructure.process.model.AgentLaunch;

import static com.minehub.agent.protocol.AgentProtocol.PROCESS_OUTPUT;

import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 创建受保护的运行环境并启动加载 Agent 的游戏进程
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@Slf4j
@RequiredArgsConstructor
public class AgentProcessLauncher {

    private final InstanceRunFiles runFiles;

    /**
     * 启动游戏进程, 在进程创建前占用运行标记
     *
     * @param root    数据根目录
     * @param id      实例 ID
     * @param command Java 可执行文件和游戏启动参数
     * @return        本次运行标识及进程
     * @throws IOException 运行环境创建或进程启动失败
     */
    public AgentLaunch launch(Path root, Long id, List<String> command) throws IOException {
        if (command == null || command.size() < 2 || command.stream().anyMatch(value -> value == null || value.isEmpty())) {
            throw new IOException("实例启动命令无效");
        }
        if (runFiles.readActive(root, id).isPresent()) throw new IOException("实例已存在运行标记");
        Path directory = runFiles.create(root, id);
        String runId = directory.getFileName().toString();
        Path agent = AgentInstaller.install(root, id, runId);
        Path instanceDirectory = root.toAbsolutePath().normalize().resolve(InstanceConstants.DIRECTORY).resolve(id.toString());
        Path agentArgument = instanceDirectory.relativize(agent.toAbsolutePath().normalize());
        List<String> actualCommand = new ArrayList<>(command);
        actualCommand.add(1, "-javaagent:" + agentArgument + "=" + directory);
        runFiles.claimActive(root, id, runId);
        try {
            try { runFiles.clearClosedOutputs(root, id, runId); }
            catch (IOException exception) { log.warn("清理已结束实例输出失败, 实例 ID: {}", id, exception); }
            Process process = new ProcessBuilder(actualCommand)
                    .directory(instanceDirectory.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(directory.resolve(PROCESS_OUTPUT).toFile()))
                    .start();
            return new AgentLaunch(runId, process);
        } catch (IOException | RuntimeException exception) {
            try { runFiles.releaseActive(root, id, runId); }
            catch (IOException cleanupException) { exception.addSuppressed(cleanupException); }
            throw exception;
        }
    }

}
