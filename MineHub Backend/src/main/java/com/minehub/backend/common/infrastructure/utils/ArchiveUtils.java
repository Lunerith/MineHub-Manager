package com.minehub.backend.common.infrastructure.utils;

import com.minehub.backend.common.infrastructure.enums.ArchiveFormat;
import lombok.experimental.UtilityClass;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 提供 ZIP 和 TAR.GZ 压缩包解压功能
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class ArchiveUtils {

    private static final int MAX_LINK_TARGET_SIZE = 4096;
    private static final int BUFFER_SIZE = 8192;
    // POSIX 权限位中的可执行标记, 对应八进制 0100, 0010 和 0001
    private static final int OWNER_EXECUTE = 64;
    private static final int GROUP_EXECUTE = 8;
    private static final int OTHERS_EXECUTE = 1;
    private static final int EXECUTE_MASK = OWNER_EXECUTE | GROUP_EXECUTE | OTHERS_EXECUTE;
    private static final int MAX_ENTRIES = 100_000;
    private static final long MAX_TOTAL_SIZE = 2L * 1024 * 1024 * 1024;

    /**
     * 将压缩包解压到新的目标目录
     *
     * @param archive       压缩包路径
     * @param directory     解压目标目录
     * @throws IOException  解压失败或压缩包内容无效
     */
    public void extract(Path archive, Path directory) throws IOException {
        Path source = archive.toAbsolutePath().normalize();
        Path target = directory.toAbsolutePath().normalize();

        if (target.getParent() == null) throw new IOException("解压目标目录无效");

        // 目标目录必须不存在, 避免覆盖已有文件
        Files.createDirectories(target.getParent());
        Files.createDirectory(target);

        try {
            String fileName = source.getFileName().toString().toLowerCase(Locale.ROOT);
            List<ArchiveLink> links = new ArrayList<>();
            ExtractionLimit limit = new ExtractionLimit();

            switch (ArchiveFormat.fromFileName(fileName)) {
                case ZIP -> extractZip(source, target, links, limit);
                case TAR_GZ -> extractTarGz(source, target, links, limit);
                case null -> throw new IOException("不支持的压缩包格式: " + fileName);
            }

            // 普通文件全部解压后再创建链接, 避免写入时通过链接越界
            createLinks(target, links);
        } catch (IOException | RuntimeException exception) {
            FileUtils.cleanupDirectory(target, exception);
            throw exception;
        }
    }

    /**
     * 解压 ZIP 文件
     *
     * @param archive       ZIP 文件路径
     * @param target        目标目录
     * @param links         待创建的符号链接
     * @param limit         解压限制
     * @throws IOException  解压失败
     */
    private void extractZip(Path archive, Path target, List<ArchiveLink> links, ExtractionLimit limit) throws IOException {
        try (ZipFile zip = ZipFile.builder().setPath(archive).get()) {
            Enumeration<ZipArchiveEntry> entries = zip.getEntries();

            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                limit.addEntry();

                Path path = resolveEntry(target, entry.getName());
                if (entry.isUnixSymlink()) {
                    if (entry.getSize() < 0 || entry.getSize() > MAX_LINK_TARGET_SIZE) throw new IOException("压缩包链接目标过长或大小未知");
                    links.add(new ArchiveLink(path, zip.getUnixSymlink(entry)));
                }
                else if (entry.isDirectory()) Files.createDirectories(path);
                else {
                    Files.createDirectories(path.getParent());
                    try (InputStream input = zip.getInputStream(entry)) { copyFile(input, path, limit); }
                    applyExecutablePermissions(path, entry.getUnixMode());
                }
            }
        }
    }

    /**
     * 解压 TAR.GZ 文件
     *
     * @param archive       TAR.GZ 文件路径
     * @param target        目标目录
     * @param links         待创建的符号链接
     * @param limit         解压限制
     * @throws IOException  解压失败
     */
    private void extractTarGz(Path archive, Path target, List<ArchiveLink> links, ExtractionLimit limit) throws IOException {
        try (InputStream input = Files.newInputStream(archive);
             GzipCompressorInputStream gzip = new GzipCompressorInputStream(input);
             TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {

            TarArchiveEntry entry;

            while ((entry = tar.getNextEntry()) != null) {
                limit.addEntry();
                Path path = resolveEntry(target, entry.getName());

                // 部分硬链接和设备条目也会被 isFile 判定为普通文件
                byte type = entry.getLinkFlag();
                if (type != TarConstants.LF_NORMAL && type != TarConstants.LF_OLDNORM
                        && type != TarConstants.LF_DIR && type != TarConstants.LF_SYMLINK) {
                    throw new IOException("不支持的 TAR 条目: " + entry.getName());
                }

                if (entry.isSymbolicLink()) links.add(new ArchiveLink(path, entry.getLinkName()));
                else if (entry.isDirectory()) Files.createDirectories(path);
                else if (entry.isFile()) {
                    Files.createDirectories(path.getParent());
                    copyFile(tar, path, limit);
                    applyExecutablePermissions(path, entry.getMode());
                } else throw new IOException("不支持的 TAR 条目: " + entry.getName());
            }
        }
    }

    /**
     * 解析并校验压缩包条目路径
     *
     * @param root          解压根目录
     * @param name          条目名称
     * @return              条目目标路径
     * @throws IOException  条目路径无效
     */
    private Path resolveEntry(Path root, String name) throws IOException {
        if (name == null || name.isBlank() || name.contains("\\") || name.contains(":")) throw new IOException("压缩包条目路径无效");
        Path relative = Path.of(name);
        if (relative.isAbsolute()) throw new IOException("压缩包不允许使用绝对路径");

        Path result = root.resolve(relative).normalize();
        if (!result.startsWith(root) || result.equals(root)) throw new IOException("压缩包条目超出目标目录: " + name);
        return result;
    }

    /**
     * 复制文件内容并限制解压后的总大小
     *
     * @param input         条目输入流
     * @param target        目标文件
     * @param limit         解压限制
     * @throws IOException  写入失败或超过限制
     */
    private void copyFile(InputStream input, Path target, ExtractionLimit limit) throws IOException {
        // 默认不覆盖已有文件
        try (OutputStream output = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int length;

            while ((length = input.read(buffer)) != -1) {
                limit.addBytes(length);
                output.write(buffer, 0, length);
            }
        }
    }

    /**
     * 创建并校验压缩包中的符号链接
     *
     * @param root          解压根目录
     * @param links         待创建的符号链接
     * @throws IOException  链接无效或创建失败
     */
    private void createLinks(Path root, List<ArchiveLink> links) throws IOException {
        for (ArchiveLink link : links) {
            if (link.target() == null || link.target().isBlank() || link.target().contains("\\") || link.target().contains(":")) {
                throw new IOException("压缩包链接目标无效");
            }

            Path linkTarget = Path.of(link.target());
            if (linkTarget.isAbsolute()) throw new IOException("压缩包链接不允许使用绝对路径");

            Path resolved = link.path().getParent().resolve(linkTarget).normalize();
            if (!resolved.startsWith(root)) throw new IOException("压缩包链接超出目标目录");

            PathUtils.createDirectories(root, link.path().getParent());
            Files.createSymbolicLink(link.path(), linkTarget);
        }

        // 确认链接的实际目标仍在解压目录内
        for (ArchiveLink link : links) {
            if (!PathUtils.contains(root, link.path())) throw new IOException("压缩包链接的实际目标超出目标目录");
        }
    }

    /**
     * 恢复文件的可执行权限
     *
     * @param file          文件路径
     * @param mode          压缩包记录的权限
     * @throws IOException  修改权限失败
     */
    private void applyExecutablePermissions(Path file, int mode) throws IOException {
        if ((mode & EXECUTE_MASK) == 0) return;
        if (!Files.getFileStore(file).supportsFileAttributeView("posix")) return;

        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file);

        if ((mode & OWNER_EXECUTE) != 0) permissions.add(PosixFilePermission.OWNER_EXECUTE);
        if ((mode & GROUP_EXECUTE) != 0) permissions.add(PosixFilePermission.GROUP_EXECUTE);
        if ((mode & OTHERS_EXECUTE) != 0) permissions.add(PosixFilePermission.OTHERS_EXECUTE);

        Files.setPosixFilePermissions(file, permissions);
    }

    /**
     * 定义压缩包中的符号链接
     *
     * @param path   链接路径
     * @param target 链接目标
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */

    private record ArchiveLink(Path path, String target) {}

    /**
     * 记录压缩包解压限制
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */

    private static class ExtractionLimit {

        private int entries;
        private long totalSize;

        /** 检查条目数量 */
        private void addEntry() throws IOException { if (++entries > MAX_ENTRIES) throw new IOException("压缩包条目数量超出限制"); }

        /**
         * 检查解压后的总大小
         *
         * @param size 本次写入字节数
         * @throws IOException 解压大小超出限制
         */
        private void addBytes(int size) throws IOException {
            totalSize += size;
            if (totalSize > MAX_TOTAL_SIZE) throw new IOException("压缩包解压大小超出限制");
        }
    }
}
