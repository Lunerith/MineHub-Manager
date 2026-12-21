package com.minehub.backend;

import com.minehub.backend.backup.infrastructure.properties.BackupProperties;
import com.minehub.backend.backup.infrastructure.storage.BackupArchive;
import com.minehub.backend.backup.infrastructure.storage.BackupFiles;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 验证归档路径边界, 资源上限与文件变化检测
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class BackupArchiveTests {

    @TempDir Path root;

    /**
     * 拒绝越界及不受支持的条目名称
     *
     * @param name 非法条目
     */
    @ParameterizedTest
    @ValueSource(strings = {"../outside", "/absolute", "files/../../outside", "files/.minehub/credential", "files/a:stream", "files/CON", "files/a\\b", "files/a/../b"})
    void rejectsInvalidEntries(String name) throws Exception {
        Path archive = archive(List.of(name));
        assertThrows(IOException.class, () -> service(new BackupProperties()).read(archive, root.resolve("restored"), "{}", 1, 1, bytes -> { }));
        assertFalse(Files.exists(root.resolve("outside")));
    }

    /** 验证大小写冲突不能发布或恢复 */
    @Test
    void rejectsCaseCollisions() throws Exception {
        Path archive = archive(List.of("files/world", "files/WORLD"));
        assertThrows(IOException.class, () -> service(new BackupProperties()).read(archive, null, "{}", 2, 2, bytes -> { }));
    }

    /** 验证省略目录条目时也检查父目录大小写与文件类型冲突 */
    @Test
    void rejectsImplicitParentCollisions() throws Exception {
        Path archive = archive(List.of("files/World/a", "files/world/b"));
        assertThrows(IOException.class, () -> service(new BackupProperties()).read(archive, null, "{}", 2, 2, bytes -> { }));
        Path second = archive(List.of("files/world", "files/world/a"));
        assertThrows(IOException.class, () -> service(new BackupProperties()).read(second, null, "{}", 2, 2, bytes -> { }));
    }

    /** 验证大小上限同时约束扫描和解压 */
    @Test
    void enforcesSizeLimit() throws Exception {
        BackupProperties limits = new BackupProperties();
        limits.setMaxBytes(1);
        Path instance = Files.createDirectory(root.resolve("instance"));
        Files.writeString(instance.resolve("world"), "larger");
        assertThrows(IOException.class, () -> service(limits).scan(instance));
        Path archive = archive(List.of("files/a", "files/b"));
        assertThrows(IOException.class, () -> service(limits).read(archive, null, "{}", 2, 2, bytes -> { }));
    }

    /** 验证清单计数与源文件变化均不能静默通过 */
    @Test
    void rejectsChangedFilesAndIncompleteManifest() throws Exception {
        BackupArchive service = service(new BackupProperties());
        Path instance = Files.createDirectory(root.resolve("instance"));
        Files.writeString(instance.resolve("world"), "original");
        var scanned = service.scan(instance);
        Files.writeString(instance.resolve("world"), "changed-longer");
        assertThrows(IOException.class, () -> service.pack(instance, root.resolve("changed.zip"), scanned, "{}", bytes -> { }));
        Path archive = archive(List.of("files/world"));
        assertThrows(IOException.class, () -> service.read(archive, null, "{}", 1, 2, bytes -> { }));
    }

    /** 验证源目录链接不会被遍历到实例外 */
    @Test
    void rejectsSourceLink() throws Exception {
        Path instance = Files.createDirectory(root.resolve("instance"));
        Path outside = Files.createDirectory(root.resolve("outside"));
        try { Files.createSymbolicLink(instance.resolve("link"), outside); }
        catch (IOException | UnsupportedOperationException exception) { assumeTrue(false, "当前环境不能创建符号链接"); }
        assertThrows(IOException.class, () -> service(new BackupProperties()).scan(instance));
    }

    /**
     * 创建隔离归档服务
     *
     * @param properties 大小限制
     */
    private BackupArchive service(BackupProperties properties) {
        return new BackupArchive(properties, new BackupFiles(new MineHubProperties(root)));
    }

    /**
     * 生成指定条目的归档样本
     *
     * @param names 文件条目
     */
    private Path archive(List<String> names) throws IOException {
        Path archive = root.resolve("sample.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(1);
                zip.closeEntry();
            }
        }
        return archive;
    }
}
