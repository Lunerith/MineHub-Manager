package com.minehub.backend.backup.infrastructure.storage;

import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * 根据服务器生成的标识定位备份与恢复工作路径
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class BackupFiles {

    private final MineHubProperties properties;

    /**
     * 检查所有已有父路径, 拒绝链接和特殊文件
     *
     * @param path 目标路径
     */
    public Path check(Path path) throws IOException {
        Path root = properties.getDataDirectory();
        Path target = path.toAbsolutePath().normalize();
        if (!target.startsWith(root) || target.equals(root)) throw new IOException("备份路径超出数据目录");
        Path current = root;
        for (Path part : root.relativize(target)) {
            current = current.resolve(part);
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) continue;
            BasicFileAttributes attributes = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || attributes.isOther() || !PathUtils.contains(root, current)) {
                throw new IOException("备份路径包含链接或特殊文件");
            }
        }
        return target;
    }

    /**
     * 创建受限目录
     *
     * @param directory 目标目录
     */
    public Path createDirectory(Path directory) throws IOException {
        check(directory);
        return PathUtils.createDirectories(properties.getDataDirectory(), directory);
    }

    /**
     * 获取实例目录
     *
     * @param id 实例 ID
     */
    public Path instance(Long id) throws IOException { return path("instances/" + identifier(id)); }

    /**
     * 获取备份归档路径
     *
     * @param instanceId 实例 ID
     * @param backupId   备份 ID
     */
    public Path archive(Long instanceId, Long backupId) throws IOException {
        return path("backups/" + identifier(instanceId) + "/" + identifier(backupId) + ".zip");
    }

    /**
     * 获取临时归档路径
     *
     * @param taskId 任务 ID
     */
    public Path temporary(Long taskId) throws IOException { return path("backups/.work/" + identifier(taskId) + ".zip"); }

    /**
     * 获取恢复暂存目录
     *
     * @param taskId 任务 ID
     */
    public Path staging(Long taskId) throws IOException { return path("instances/.restore-" + identifier(taskId)); }

    /**
     * 获取原实例回滚目录
     *
     * @param taskId 任务 ID
     */
    public Path rollback(Long taskId) throws IOException { return path("instances/.rollback-" + identifier(taskId)); }

    /**
     * 获取备份删除暂存文件
     *
     * @param taskId 任务 ID
     */
    public Path deleted(Long taskId) throws IOException { return path("backups/.work/delete-" + identifier(taskId) + ".zip"); }

    /**
     * 将内部相对路径限制在数据目录
     *
     * @param relative 内部路径
     */
    private Path path(String relative) throws IOException { return check(properties.getDataDirectory().resolve(relative)); }

    /**
     * 校验内部标识
     *
     * @param id 业务 ID
     */
    private String identifier(Long id) throws IOException {
        if (id == null || id <= 0) throw new IOException("备份标识无效");
        return id.toString();
    }
}
