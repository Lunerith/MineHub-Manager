package com.minehub.backend.common.infrastructure.utils;

import com.minehub.backend.common.infrastructure.enums.OperatingPlatform;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.NonNull;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * 提供临时目录清理和文件恢复操作
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class FileUtils {

    private static final int MOVE_RETRIES = 10;      // Windows 目录短暂被占用时的最大重试次数
    private static final int RETRY_DELAY_MS = 150;   // 两次移动之间的等待毫秒数

    /**
     * 移动目录且不覆盖目标, Windows 上进程退出后文件句柄可能仍未释放
     *
     * @param source 原目录
     * @param target 目标目录
     */
    public void moveDirectory(Path source, Path target) throws IOException {
        for (int retries = 0; ; retries++) {
            try {
                Files.move(source, target);
                return;
            } catch (AccessDeniedException exception) {
                if (retries >= MOVE_RETRIES || OperatingPlatform.fromName(System.getProperty("os.name")) != OperatingPlatform.WINDOWS) {
                    throw exception;
                }
                try { Thread.sleep(RETRY_DELAY_MS); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    exception.addSuppressed(interrupted);
                    throw exception;
                }
            }
        }
    }

    /**
     * 删除本次创建的临时目录
     *
     * @param directory     临时目录
     * @throws IOException  清理失败
     */
    public void deleteDirectory(Path directory) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {

            /**
             * Windows 目录联接可能同时标记为目录和特殊文件, 仅删除联接本身
             *
             * @param dir        当前目录
             * @param attributes 目录属性
             */
            @Override
            public @NonNull FileVisitResult preVisitDirectory(@NonNull Path dir, @NonNull BasicFileAttributes attributes) throws IOException {
                if (!attributes.isOther()) return FileVisitResult.CONTINUE;
                Files.delete(dir);
                return FileVisitResult.SKIP_SUBTREE;
            }

            /**
             * 删除文件或链接本身
             *
             * @param file       文件路径
             * @param attributes 文件属性
             */
            @Override
            public @NonNull FileVisitResult visitFile(@NonNull Path file, @NonNull BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            /**
             * 子项清理完成后删除空目录
             *
             * @param dir       当前目录
             * @param exception 遍历异常
             */
            @Override
            public @NonNull FileVisitResult postVisitDirectory(@NonNull Path dir, IOException exception) throws IOException {
                if (exception != null) throw exception;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * 清理失败时保留原始异常
     *
     * @param directory 本次操作创建的目录
     * @param cause     原始异常
     */
    public void cleanupDirectory(Path directory, Exception cause) {
        try { deleteDirectory(directory); }
        catch (IOException | RuntimeException exception) { cause.addSuppressed(exception); }
    }

    /**
     * 恢复数据库操作前的文件名
     *
     * @param current  当前路径
     * @param original 原始路径
     * @param cause    数据库操作异常
     */
    public void restore(Path current, Path original, Exception cause) {
        try { Files.move(current, original); }
        catch (IOException | RuntimeException exception) { cause.addSuppressed(exception); }
    }
}
