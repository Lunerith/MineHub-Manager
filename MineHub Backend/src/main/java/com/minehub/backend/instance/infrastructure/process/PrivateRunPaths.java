package com.minehub.backend.instance.infrastructure.process;

import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * 校验实例私有运行路径及其文件权限
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
final class PrivateRunPaths {

    static final String RUN_ROOT = ".minehub";
    static final String RUNS = "runs";
    static final String RUN_ID = "run-id";

    private PrivateRunPaths() { }

    /**
     * 区分文件不存在与权限或其他访问错误
     *
     * @param path 待检查路径
     * @return     路径是否存在
     */
    static boolean existsChecked(Path path) throws IOException {
        try {
            Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return true;
        } catch (NoSuchFileException exception) {
            return false;
        }
    }

    /**
     * 创建受保护的目录或验证已有目录
     *
     * @param parent 父目录
     * @param path   目标目录
     * @return       目标目录
     */
    static Path privateDirectory(Path parent, Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectory(path);
            restrict(path, true);
        }
        verify(path, true);
        if (!path.toRealPath().startsWith(parent.toRealPath())) throw new IOException("实例运行目录越界");
        return path;
    }

    /**
     * 创建并设置权限后写入新文件
     *
     * @param path    文件路径
     * @param content 文件内容
     */
    static void writeNewPrivate(Path path, byte[] content) throws IOException {
        Files.createFile(path);
        restrict(path, false);
        verifyChild(path.getParent(), path);
        Files.write(path, content, LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * 限制路径访问权限
     *
     * @param path      目标路径
     * @param directory 是否为目录
     */
    static void restrict(Path path, boolean directory) throws IOException {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(path, directory
                    ? Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
                    : Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            return;
        }
        AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IOException("无法设置实例运行文件权限");
        AclEntry.Builder entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner())
                .setPermissions(EnumSet.allOf(AclEntryPermission.class));
        if (directory) entry.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
        view.setAcl(java.util.List.of(entry.build()));
    }

    /**
     * 验证文件类型与访问权限
     *
     * @param path      目标路径
     * @param directory 是否为目录
     */
    static void verify(Path path, boolean directory) throws IOException {
        if (Files.isSymbolicLink(path) || (directory ? !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                : !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))) throw new IOException("实例运行路径无效");
        if (Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther()) {
            throw new IOException("实例运行路径无效");
        }
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> allowed = directory
                    ? Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
                    : Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            if (!allowed.containsAll(Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS))) {
                throw new IOException("实例运行路径权限不安全");
            }
            return;
        }
        AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IOException("无法验证实例运行路径权限");
        UserPrincipal owner = view.getOwner();
        for (AclEntry entry : view.getAcl()) {
            if (entry.type() == AclEntryType.ALLOW && !entry.principal().equals(owner) && !entry.permissions().isEmpty()) {
                throw new IOException("实例运行路径权限不安全");
            }
        }
    }

    /**
     * 验证运行目录及其受保护的父目录
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 运行标识
     */
    static Path resolveRunDirectory(Path root, Long id, String runId) throws IOException {
        if (id == null || id <= 0 || runId == null) throw new IOException("实例运行标识无效");
        try {
            if (!UUID.fromString(runId).toString().equals(runId)) throw new IOException("实例运行标识无效");
        } catch (IllegalArgumentException exception) { throw new IOException("实例运行标识无效", exception); }
        Path base = root.toAbsolutePath().normalize();
        Path directory = base.resolve(InstanceConstants.DIRECTORY)
                .resolve(id.toString()).resolve(RUN_ROOT).resolve(RUNS).resolve(runId);
        Path current = base;
        for (Path part : base.relativize(directory)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)
                    || Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther()) {
                throw new IOException("实例运行路径包含无效目录");
            }
        }
        Path runs = directory.getParent();
        Path privateRoot = runs.getParent();
        verify(privateRoot, true);
        verify(runs, true);
        verify(directory, true);
        UserPrincipal owner = Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS);
        if (!owner.equals(Files.getOwner(privateRoot, LinkOption.NOFOLLOW_LINKS))
                || !owner.equals(Files.getOwner(runs, LinkOption.NOFOLLOW_LINKS))
                || !PathUtils.contains(base, directory)
                || !directory.toRealPath().startsWith(privateRoot.toRealPath())) throw new IOException("实例运行目录越界或所有者不一致");
        Path runIdFile = directory.resolve(RUN_ID);
        verifyChild(directory, runIdFile);
        if (Files.size(runIdFile) != runId.length()) throw new IOException("实例运行标识不匹配");
        try (InputStream input = Files.newInputStream(runIdFile, LinkOption.NOFOLLOW_LINKS)) {
            if (!runId.equals(new String(input.readNBytes(128), StandardCharsets.UTF_8))) throw new IOException("实例运行标识不匹配");
        }
        return directory;
    }

    /**
     * 验证运行目录内的文件和所有者
     *
     * @param directory 运行目录
     * @param file      文件路径
     */
    static void verifyChild(Path directory, Path file) throws IOException {
        verify(file, false);
        if (!Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS).equals(Files.getOwner(file, LinkOption.NOFOLLOW_LINKS))
                || !file.toRealPath().startsWith(directory.toRealPath())) throw new IOException("实例运行文件无效");
    }
}
