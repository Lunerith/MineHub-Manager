package com.minehub.agent;

import static com.minehub.agent.protocol.AgentProtocol.PROCESS_OUTPUT;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * 限制 Agent 私有进程输出的磁盘占用
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
final class AgentOutputLimit {

    private static final long OUTPUT_LIMIT = 16L * 1024 * 1024;

    /**
     * 定期截断过大的私有进程输出, 不依赖后端在线
     *
     * @param directory 受保护的运行目录
     * @param hub       实时输出与提示
     */
    static void run(Path directory, MineHubAgent.OutputHub hub) {
        Path output = directory.resolve(PROCESS_OUTPUT);
        try {
            while (true) {
                Thread.sleep(250);
                AgentRunFiles.verifyPrivate(output, false);
                if (!Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS)
                        .equals(Files.getOwner(output, LinkOption.NOFOLLOW_LINKS))) throw new IOException("输出文件所有者不一致");
                try (FileChannel channel = FileChannel.open(output, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                    if (channel.size() > OUTPUT_LIMIT) {
                        channel.truncate(0);
                        byte[] notice = "[MineHub] 私有进程输出超过上限, 已清理\n".getBytes(StandardCharsets.UTF_8);
                        hub.publish(notice, 0, notice.length);
                    }
                }
            }
        } catch (IOException | SecurityException ignored) {
            byte[] notice = "[MineHub] 无法限制私有进程输出大小\n".getBytes(StandardCharsets.UTF_8);
            hub.publish(notice, 0, notice.length);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
