package com.minehub.backend;

import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.process.model.RunInformation;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.service.InstanceRunProtection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.AccessDeniedException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/**
 * 验证实例运行凭据和进程信息的隔离及路径约束
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceRunFilesTests {

    @TempDir
    Path root;

    private final InstanceRunFiles files = new InstanceRunFiles();

    /** 验证每次运行使用新标识和凭据, 重新读取不改变凭据 */
    @Test
    void createsSeparateRunsAndKeepsCredentials() throws IOException {
        Path first = files.create(root, 1L);
        Path second = files.create(root, 1L);
        String firstId = first.getFileName().toString();
        String secondId = second.getFileName().toString();
        byte[] credential = files.readCredential(root, 1L, firstId);
        assertEquals(32, credential.length);
        assertNotEquals(firstId, secondId);
        assertFalse(java.util.Arrays.equals(credential, files.readCredential(root, 1L, secondId)));
        assertArrayEquals(credential, new InstanceRunFiles().readCredential(root, 1L, firstId));
        assertEquals(0, Files.size(first.resolve("process-output")));
    }

    /** 验证运行标记不会覆盖已有实例, 损坏时也不会视为已停止 */
    @Test
    void reservesAndValidatesActiveRun() throws IOException {
        Path directory = files.create(root, 8L);
        String runId = directory.getFileName().toString();
        Path otherDirectory = files.create(root, 8L);
        String otherRunId = otherDirectory.getFileName().toString();
        assertTrue(files.readActive(root, 8L).isEmpty());
        files.claimActive(root, 8L, runId);
        assertEquals(runId, files.readActive(root, 8L).orElseThrow());
        assertThrows(IOException.class, () -> files.claimActive(root, 8L, otherRunId));
        assertEquals(runId, files.readActive(root, 8L).orElseThrow());
        Files.writeString(directory.getParent().getParent().resolve("active"), "broken");
        assertThrows(IOException.class, () -> files.readActive(root, 8L));
        assertThrows(IOException.class, () -> files.claimActive(root, 8L, otherRunId));
    }

    /** 验证只清理已确认结束的历史输出 */
    @Test
    void clearsOnlyClosedRunOutputs() throws IOException {
        Path old = files.create(root, 10L);
        String oldId = old.getFileName().toString();
        files.claimActive(root, 10L, oldId);
        Files.writeString(old.resolve("process-output"), "old");
        files.releaseActive(root, 10L, oldId);
        Path unknown = files.create(root, 10L);
        Files.writeString(unknown.resolve("process-output"), "unknown");
        Path current = files.create(root, 10L);
        String currentId = current.getFileName().toString();
        files.claimActive(root, 10L, currentId);
        files.clearClosedOutputs(root, 10L, currentId);
        assertFalse(Files.exists(old.resolve("process-output")));
        assertTrue(Files.exists(old.resolve("credential")));
        assertTrue(Files.exists(unknown.resolve("process-output")));
        assertTrue(Files.exists(current.resolve("process-output")));
        assertThrows(IOException.class, () -> files.clearClosedOutputs(root, 10L, oldId));
    }

    /** 验证无法读取运行标记时不能作为标记不存在处理 */
    @Test
    void rejectsInaccessibleActiveMarker() throws IOException {
        Path directory = files.create(root, 9L);
        String runId = directory.getFileName().toString();
        files.claimActive(root, 9L, runId);
        Path active = directory.getParent().getParent().resolve("active");
        try (var mocked = mockStatic(Files.class, CALLS_REAL_METHODS)) {
            mocked.when(() -> Files.readAttributes(active, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS))
                    .thenThrow(new AccessDeniedException(active.toString()));
            assertThrows(AccessDeniedException.class, () -> files.readActive(root, 9L));
            InstanceRunProtection protection = new InstanceRunProtection(files, new MineHubProperties(root));
            assertThrows(BusinessException.class, () -> protection.requireInactive(9L));
        }
    }

    /** 验证运行信息可以原子更新并拒绝错误身份 */
    @Test
    void writesAndValidatesInformation() throws IOException {
        Path directory = files.create(root, 2L);
        String runId = directory.getFileName().toString();
        RunInformation initial = new RunInformation(runId, 123, Instant.parse("2026-12-19T00:00:00Z"), 12345);
        files.writeInformation(root, 2L, initial);
        assertEquals(initial, files.readInformation(root, 2L, runId));
        RunInformation updated = new RunInformation(runId, 456, initial.start(), 54321);
        files.writeInformation(root, 2L, updated);
        assertEquals(updated, files.readInformation(root, 2L, runId));
        assertThrows(IOException.class, () -> files.writeInformation(root, 2L, new RunInformation(runId, -1, initial.start(), 1)));
        Files.writeString(directory.resolve("process.properties"), "runId=other\npid=456\nstart=2026-12-19T00:00:00Z\nport=12345\n");
        assertThrows(IOException.class, () -> files.readInformation(root, 2L, runId));
    }

    /** 验证错误运行标识和损坏的运行标识文件不能读取凭据 */
    @Test
    void rejectsInvalidRunIdentifiers() throws IOException {
        Path directory = files.create(root, 3L);
        String runId = directory.getFileName().toString();
        assertThrows(IOException.class, () -> files.readCredential(root, 3L, "../../outside"));
        assertThrows(IOException.class, () -> files.readCredential(root, 4L, runId));
        Files.writeString(directory.resolve("run-id"), "00000000-0000-0000-0000-000000000000", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> files.readCredential(root, 3L, runId));
    }

    /** 验证 Linux 凭据权限过宽时拒绝读取 */
    @Test
    @EnabledOnOs(OS.LINUX)
    void rejectsInsecureCredentialPermissions() throws IOException {
        Path directory = files.create(root, 5L);
        Path credential = directory.resolve("credential");
        Files.setPosixFilePermissions(credential, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OTHERS_READ));
        assertThrows(IOException.class, () -> files.readCredential(root, 5L, directory.getFileName().toString()));
    }

    /** 验证 Windows 凭据允许其他账户访问时拒绝读取 */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void rejectsInsecureCredentialAcl() throws IOException {
        AclFileAttributeView rootView = Files.getFileAttributeView(root, AclFileAttributeView.class);
        var owner = rootView.getOwner();
        var other = rootView.getAcl().stream().map(AclEntry::principal)
                .filter(principal -> !principal.equals(owner)).findFirst().orElseThrow();
        Path directory = files.create(root, 7L);
        AclFileAttributeView view = Files.getFileAttributeView(directory.resolve("credential"), AclFileAttributeView.class);
        var entries = new java.util.ArrayList<>(view.getAcl());
        entries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(other)
                .setPermissions(AclEntryPermission.READ_DATA).build());
        view.setAcl(entries);
        assertThrows(IOException.class, () -> files.readCredential(root, 7L, directory.getFileName().toString()));
    }

    /** 验证运行目录符号链接不会写入实例目录之外 */
    @Test
    void rejectsRunRootLink() throws IOException {
        Path instance = Files.createDirectories(root.resolve("instances").resolve("6"));
        Path outside = Files.createDirectory(root.resolve("outside"));
        try { Files.createSymbolicLink(instance.resolve(".minehub"), outside); }
        catch (IOException | UnsupportedOperationException | SecurityException exception) {
            assumeTrue(false, "当前环境不支持创建符号链接");
        }
        assertThrows(IOException.class, () -> files.create(root, 6L));
        try (var children = Files.list(outside)) { assertEquals(0, children.count()); }
    }
}
