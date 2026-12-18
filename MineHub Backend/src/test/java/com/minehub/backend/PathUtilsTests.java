package com.minehub.backend;

import com.minehub.backend.common.infrastructure.utils.FileUtils;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/**
 * 验证目录创建和清理边界
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class PathUtilsTests {

    @TempDir
    Path directory;

    /** 拒绝越界路径并保留已有文件 */
    @Test
    void rejectsOutsideDirectories() throws IOException {
        Path root = directory.resolve("root");
        Path child = root.resolve("nested/child");
        assertEquals(child, PathUtils.createDirectories(root, child));
        assertTrue(PathUtils.contains(root, child));
        assertThrows(IOException.class, () -> PathUtils.createDirectories(root, root.resolve("../outside")));
        assertFalse(Files.exists(directory.resolve("outside")));
        Path keep = Files.writeString(root.resolve("keep"), "keep");
        assertThrows(IOException.class, () -> PathUtils.createDirectories(root, keep.resolve("child")));
        FileUtils.deleteDirectory(child.getParent());
        assertFalse(Files.exists(child));
        assertEquals("keep", Files.readString(keep));
    }

    /** 验证 Windows 短暂占用后可以完成移动, 遇到同名目录则保留原目录 */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void retriesTemporaryAccessDenial() throws IOException {
        Path source = Files.createDirectory(directory.resolve("source"));
        Path target = directory.resolve("target");
        try (var files = mockStatic(Files.class)) {
            files.when(() -> Files.move(source, target))
                    .thenThrow(new AccessDeniedException(source.toString()))
                    .thenReturn(target);
            FileUtils.moveDirectory(source, target);
            files.verify(() -> Files.move(source, target), times(2));
        }
        Files.createDirectory(target);
        assertThrows(IOException.class, () -> FileUtils.moveDirectory(source, target));
        assertTrue(Files.isDirectory(source));
    }

    /** 模拟 Windows 目录联接的文件属性, 确认遍历不会进入联接目标 */
    @Test
    void skipsJunctionContents() throws IOException {
        Path junction = directory.resolve("link");
        BasicFileAttributes attributes = mock(BasicFileAttributes.class);
        when(attributes.isDirectory()).thenReturn(true);
        when(attributes.isOther()).thenReturn(true);
        try (var files = mockStatic(Files.class)) {
            files.when(() -> Files.exists(directory, LinkOption.NOFOLLOW_LINKS)).thenReturn(true);
            files.when(() -> Files.walkFileTree(eq(directory), any())).thenAnswer(call -> {
                FileVisitor<Path> visitor = call.getArgument(1);
                assertEquals(FileVisitResult.SKIP_SUBTREE, visitor.preVisitDirectory(junction, attributes));
                return directory;
            });
            FileUtils.deleteDirectory(directory);
            files.verify(() -> Files.delete(junction));
        }
    }

    /** 拒绝通过链接创建子目录, 清理时仅删除链接 */
    @Test
    void preservesLinkTarget() throws IOException {
        Path root = Files.createDirectory(directory.resolve("root"));
        Path outside = Files.createDirectory(directory.resolve("outside"));
        Path link = root.resolve("link");
        try { Files.createSymbolicLink(link, outside); }
        catch (IOException | UnsupportedOperationException | SecurityException exception) {
            assumeTrue(false, "当前环境不支持创建符号链接");
        }
        assertThrows(IOException.class, () -> PathUtils.createDirectories(root, link.resolve("child")));
        assertFalse(PathUtils.contains(root, link));
        FileUtils.deleteDirectory(root);
        assertFalse(Files.exists(outside.resolve("child")));
        assertTrue(Files.exists(outside));
    }
}
