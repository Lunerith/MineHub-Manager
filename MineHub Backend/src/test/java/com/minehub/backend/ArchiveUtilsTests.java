package com.minehub.backend;

import com.minehub.backend.common.infrastructure.utils.ArchiveUtils;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 验证压缩包解压及路径边界
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class ArchiveUtilsTests {

    @TempDir
    Path directory;

    /** 验证 ZIP 普通文件及嵌套目录 */
    @Test
    void extractsZip() throws IOException {
        Path archive = zip("jdk/bin/java.exe");
        Path target = directory.resolve("result");
        ArchiveUtils.extract(archive, target);
        assertEquals("content", Files.readString(target.resolve("jdk/bin/java.exe")));
    }

    /** 验证 TAR.GZ 普通文件及嵌套目录 */
    @Test
    void extractsTarGz() throws IOException {
        Path archive = tar("jdk/bin/java", false);
        Path target = directory.resolve("result");
        ArchiveUtils.extract(archive, target);
        assertEquals("content", Files.readString(target.resolve("jdk/bin/java")));
    }

    /** 验证越界 ZIP 条目被拒绝且已写入文件被清理 */
    @Test
    void rejectsZipTraversalAndCleansPartialFiles() throws IOException {
        Path archive = directory.resolve("bad.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive))) {
            output.putNextEntry(new ZipEntry("valid.txt"));
            output.write("content".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            output.putNextEntry(new ZipEntry("../escape.txt"));
            output.write(1);
            output.closeEntry();
        }
        Path target = directory.resolve("result");
        assertThrows(IOException.class, () -> ArchiveUtils.extract(archive, target));
        assertFalse(Files.exists(target));
        assertFalse(Files.exists(directory.resolve("escape.txt")));
    }

    /** 验证越界 TAR 条目被拒绝 */
    @Test
    void rejectsTarTraversal() throws IOException {
        Path archive = tar("../escape.txt", false);
        Path target = directory.resolve("result");
        assertThrows(IOException.class, () -> ArchiveUtils.extract(archive, target));
        assertFalse(Files.exists(target));
        assertFalse(Files.exists(directory.resolve("escape.txt")));
    }

    /** 验证硬链接不会被解压为空文件 */
    @Test
    void rejectsHardLinks() throws IOException {
        Path archive = directory.resolve("hard-link.tar.gz");
        try (var output = new TarArchiveOutputStream(new GzipCompressorOutputStream(Files.newOutputStream(archive)))) {
            TarArchiveEntry link = new TarArchiveEntry("jdk/bin/java", TarConstants.LF_LINK);
            link.setLinkName("jdk/lib/java");
            output.putArchiveEntry(link);
            output.closeArchiveEntry();
        }
        Path target = directory.resolve("result");
        assertThrows(IOException.class, () -> ArchiveUtils.extract(archive, target));
        assertFalse(Files.exists(target));
    }

    /** 验证越界符号链接被拒绝 */
    @Test
    void rejectsEscapingSymbolicLink() throws IOException {
        Path archive = tar("jdk/link", true);
        Path target = directory.resolve("result");
        assertThrows(IOException.class, () -> ArchiveUtils.extract(archive, target));
        assertFalse(Files.exists(target));
    }

    /** 验证受支持环境中的压缩包内部符号链接 */
    @Test
    void extractsInternalSymbolicLink() throws IOException {
        Path probe = directory.resolve("probe");
        try { Files.createSymbolicLink(probe, Path.of("probe-target")); }
        catch (IOException | UnsupportedOperationException | SecurityException exception) {
            assumeTrue(false, "当前环境不支持创建符号链接");
        }
        Files.delete(probe);
        Path archive = directory.resolve("links.tar.gz");
        try (var output = new TarArchiveOutputStream(new GzipCompressorOutputStream(Files.newOutputStream(archive)))) {
            TarArchiveEntry file = new TarArchiveEntry("jdk/lib/java");
            file.setSize(7);
            output.putArchiveEntry(file);
            output.write("content".getBytes(StandardCharsets.UTF_8));
            output.closeArchiveEntry();
            TarArchiveEntry link = new TarArchiveEntry("jdk/bin/java", (byte) '2');
            link.setLinkName("../lib/java");
            output.putArchiveEntry(link);
            output.closeArchiveEntry();
        }
        Path target = directory.resolve("result");
        ArchiveUtils.extract(archive, target);
        assertTrue(Files.isSymbolicLink(target.resolve("jdk/bin/java")));
        assertEquals("content", Files.readString(target.resolve("jdk/bin/java")));
    }

    /** 验证已有目录不被覆盖 */
    @Test
    void preservesExistingDirectory() throws IOException {
        Path archive = zip("file.txt");
        Path target = directory.resolve("existing");
        Files.createDirectory(target);
        Files.writeString(target.resolve("keep.txt"), "保留");
        assertThrows(IOException.class, () -> ArchiveUtils.extract(archive, target));
        assertEquals("保留", Files.readString(target.resolve("keep.txt")));
    }

    /**
     * 创建测试 ZIP
     *
     * @param name        条目名称
     * @return            压缩包路径
     * @throws IOException 创建失败
     */
    private Path zip(String name) throws IOException {
        Path path = directory.resolve("sample.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(path))) {
            output.putNextEntry(new ZipEntry(name));
            output.write("content".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return path;
    }

    /**
     * 创建测试 TAR.GZ
     *
     * @param name        条目名称
     * @param link        是否创建越界链接
     * @return            压缩包路径
     * @throws IOException 创建失败
     */
    private Path tar(String name, boolean link) throws IOException {
        Path path = directory.resolve("sample.tar.gz");
        try (var output = new TarArchiveOutputStream(new GzipCompressorOutputStream(Files.newOutputStream(path)))) {
            TarArchiveEntry entry = link ? new TarArchiveEntry(name, (byte) '2') : new TarArchiveEntry(name);
            if (link) entry.setLinkName("../../outside");
            else entry.setSize("content".getBytes(StandardCharsets.UTF_8).length);
            output.putArchiveEntry(entry);
            if (!link) output.write("content".getBytes(StandardCharsets.UTF_8));
            output.closeArchiveEntry();
        }
        return path;
    }
}
