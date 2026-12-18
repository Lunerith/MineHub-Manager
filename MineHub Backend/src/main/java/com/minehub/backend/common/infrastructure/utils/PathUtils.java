package com.minehub.backend.common.infrastructure.utils;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * 校验数据目录及其子路径的边界
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class PathUtils {

    /**
     * 逐级检查子目录再创建下一层, 避免经过已有链接写出根目录
     *
     * @param root      允许的根目录
     * @param directory 需要创建的目录
     */
    public Path createDirectories(Path root, Path directory) throws IOException {
        Path base = root.toAbsolutePath().normalize();
        Path target = directory.toAbsolutePath().normalize();
        if (!target.startsWith(base)) throw new IOException("目录超出允许范围");

        Files.createDirectories(base);
        if (target.equals(base)) return target;
        Path realRoot = base.toRealPath();
        Path current = base;
        for (Path part : base.relativize(target)) {
            current = current.resolve(part);
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) Files.createDirectories(current);
            if (Files.isSymbolicLink(current) || !Files.isDirectory(current) || !current.toRealPath().startsWith(realRoot)) {
                throw new IOException("目录无效或超出允许范围");
            }
        }
        return target;
    }

    /**
     * 校验已有子路径及其真实位置
     *
     * @param root 允许的根目录
     * @param path 已有路径
     */
    public boolean contains(Path root, Path path) throws IOException {
        return path.normalize().startsWith(root) && path.toRealPath().startsWith(root.toRealPath());
    }
}
