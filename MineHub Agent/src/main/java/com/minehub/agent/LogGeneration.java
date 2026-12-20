package com.minehub.agent;

import static com.minehub.agent.protocol.AgentProtocol.LOG_GENERATION;
import static com.minehub.agent.protocol.AgentProtocol.LOG_CURRENT;
import static com.minehub.agent.protocol.AgentProtocol.LOG_UNCERTAIN;
import static com.minehub.agent.protocol.AgentProtocol.LOG_UNKNOWN;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * 在服务端启动前观察日志文件的创建, 保留本次运行的来源证据
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
final class LogGeneration {

    /**
     * 注册日志目录监听或记录启动前不存在日志文件
     *
     * @param directory 受保护的运行目录
     */
    static void observe(Path directory) throws IOException {
        Path logs = Path.of("").toAbsolutePath().normalize().resolve("logs");
        if (missing(logs)) {
            AgentRunFiles.writeInformation(directory, LOG_GENERATION, LOG_UNCERTAIN + "\n");
            return;
        }
        BasicFileAttributes attributes = Files.readAttributes(logs, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || attributes.isOther() || !attributes.isDirectory()) return;
        WatchService watch = FileSystems.getDefault().newWatchService();
        try {
            logs.register(watch, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_DELETE);
            boolean current = missing(logs.resolve("latest.log"));
            if (current) {
                AgentRunFiles.writeInformation(directory, LOG_GENERATION, LOG_CURRENT + "\n");
            }
            Thread.ofPlatform().daemon().name("minehub-log-generation").start(() -> follow(directory, watch, current, !current));
        } catch (IOException | RuntimeException exception) {
            watch.close();
            throw exception;
        }
    }

    /**
     * 仅在明确不存在时返回真
     *
     * @param path 待检查路径
     */
    private static boolean missing(Path path) throws IOException {
        try {
            Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return false;
        } catch (NoSuchFileException exception) {
            return true;
        }
    }

    /**
     * 记录日志创建事件, 监听溢出时保留不连续提示
     *
     * @param directory 受保护的运行目录
     * @param watch     日志目录监听
     * @param current   是否已确认本次运行日志
     * @param observed  是否已观察到日志文件
     */
    private static void follow(Path directory, WatchService watch, boolean current, boolean observed) {
        boolean uncertain = false;
        try (watch) {
            while (true) {
                WatchKey key = watch.take();
                for (var event : key.pollEvents()) {
                    if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                        uncertain = true;
                        AgentRunFiles.writeInformation(directory, LOG_GENERATION, current ? LOG_UNCERTAIN + "\n" : LOG_UNKNOWN + "\n");
                    }
                    else if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE
                            && Path.of("latest.log").equals(event.context())) {
                        if (current && observed) uncertain = true;
                        current = true;
                        observed = true;
                        AgentRunFiles.writeInformation(directory, LOG_GENERATION, uncertain ? LOG_UNCERTAIN + "\n" : LOG_CURRENT + "\n");
                    }
                }
                if (!key.reset()) {
                    AgentRunFiles.writeInformation(directory, LOG_GENERATION, current ? LOG_UNCERTAIN + "\n" : LOG_UNKNOWN + "\n");
                    return;
                }
            }
        } catch (IOException ignored) {
            // 无法记录日志来源时由后端保守处理
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
