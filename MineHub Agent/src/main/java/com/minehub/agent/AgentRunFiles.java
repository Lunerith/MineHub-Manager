package com.minehub.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.Set;

/**
 * 校验并发布 Agent 的受保护运行文件
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
final class AgentRunFiles {

    /**
     * 原子发布进程身份和连接信息
     *
     * @param directory 受保护的运行目录
     * @param name      信息文件名
     * @param content   进程身份和端口
     */
    static void writeInformation(Path directory, String name, String content) throws IOException {
        Path temporary = Files.createTempFile(directory, "endpoint-", ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            Files.move(temporary, directory.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * 检查运行目录和文件的访问权限, 无法确认时拒绝启动
     *
     * @param path      待检查路径
     * @param directory 是否为目录
     */
    static void verifyPrivate(Path path, boolean directory) throws IOException {
        if (Files.isSymbolicLink(path) || (directory ? !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                : !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Agent 运行路径无效");
        }
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
            Set<PosixFilePermission> allowed = directory
                    ? Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
                    : Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            if (!allowed.containsAll(permissions)) throw new IOException("Agent 运行路径权限不安全");
        } else {
            AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) throw new IOException("无法验证 Agent 运行路径权限");
            UserPrincipal owner = view.getOwner();
            for (AclEntry entry : view.getAcl()) {
                if (entry.type() == AclEntryType.ALLOW && !entry.principal().equals(owner) && !entry.permissions().isEmpty()) {
                    throw new IOException("Agent 运行路径权限不安全");
                }
            }
        }
    }
}
