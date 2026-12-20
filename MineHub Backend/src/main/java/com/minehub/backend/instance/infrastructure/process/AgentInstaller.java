package com.minehub.backend.instance.infrastructure.process;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.jar.JarInputStream;

import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.resolveRunDirectory;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.writeNewPrivate;

/**
 * 校验并安装随后端发布的 Agent
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
final class AgentInstaller {

    private static final String AGENT_FILE = "agent.jar";
    private static final int MAX_AGENT_SIZE = 4 * 1024 * 1024;

    private AgentInstaller() { }

    /**
     * 将随后端发布的 Agent 复制到本次运行的私有目录
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 运行标识
     * @return      可传给 Java 启动参数的 Agent 路径
     * @throws IOException Agent 不存在, 内容无效或文件创建失败
     */
    static Path install(Path root, Long id, String runId) throws IOException {
        Path directory = resolveRunDirectory(root, id, runId);
        byte[] bytes;
        try (InputStream input = AgentInstaller.class.getResourceAsStream("/minehub/agent.jar")) {
            if (input == null) throw new IOException("后端构建中缺少 Agent");
            bytes = input.readNBytes(MAX_AGENT_SIZE + 1);
        }
        if (bytes.length == 0 || bytes.length > MAX_AGENT_SIZE) throw new IOException("Agent 大小无效");
        try (JarInputStream jar = new JarInputStream(new java.io.ByteArrayInputStream(bytes))) {
            if (jar.getManifest() == null || !"com.minehub.agent.MineHubAgent".equals(
                    jar.getManifest().getMainAttributes().getValue("Premain-Class"))) throw new IOException("Agent JAR 无效");
        }
        Path destination = directory.resolve(AGENT_FILE);
        writeNewPrivate(destination, bytes);
        return destination;
    }
}
