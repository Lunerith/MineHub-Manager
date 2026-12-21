package com.minehub.backend.backup.infrastructure.storage;

import com.minehub.backend.backup.infrastructure.properties.BackupProperties;
import lombok.RequiredArgsConstructor;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.zip.CRC32;

/**
 * 流式创建和校验实例归档, 拒绝链接与越界条目
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class BackupArchive {

    private static final int MAX_MANIFEST_BYTES = 4 * 1024 * 1024;
    private final BackupProperties limits;
    private final BackupFiles paths;

    /**
     * 扫描普通文件与目录, 排除私有运行目录
     *
     * @param directory 实例目录
     */
    public List<Entry> scan(Path directory) throws IOException {
        paths.check(directory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("实例目录不存在");
        List<Entry> entries = new ArrayList<>();
        long[] size = {0};
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public @NonNull FileVisitResult preVisitDirectory(@NonNull Path path, @NonNull BasicFileAttributes attributes) throws IOException {
                if (path.equals(directory)) return FileVisitResult.CONTINUE;
                if (path.equals(directory.resolve(".minehub"))) return FileVisitResult.SKIP_SUBTREE;
                add(path, attributes, true);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public @NonNull FileVisitResult visitFile(@NonNull Path path, @NonNull BasicFileAttributes attributes) throws IOException {
                if (path.equals(directory.resolve(".minehub")) && attributes.isDirectory()) return FileVisitResult.SKIP_SUBTREE;
                add(path, attributes, false);
                return FileVisitResult.CONTINUE;
            }

            private void add(Path path, BasicFileAttributes attributes, boolean directoryEntry) throws IOException {
                if (attributes.isSymbolicLink() || attributes.isOther() || (!directoryEntry && !attributes.isRegularFile())) {
                    throw new IOException("实例包含不支持的链接或特殊文件: " + directory.relativize(path));
                }
                paths.check(path);
                String name = directory.relativize(path).toString().replace('\\', '/');
                validateName("files/" + name + (directoryEntry ? "/" : ""));
                if (entries.size() >= limits.getMaxEntries()) throw new IOException("实例文件数量超过备份上限");
                if (!directoryEntry) {
                    if (attributes.size() > limits.getMaxBytes() - size[0]) throw new IOException("实例大小超过备份上限");
                    size[0] += attributes.size();
                }
                entries.add(new Entry(name, directoryEntry, directoryEntry ? 0 : attributes.size(), directoryEntry ? 0 : attributes.lastModifiedTime().toMillis()));
            }
        });
        entries.sort(java.util.Comparator.comparing(Entry::name));
        return entries;
    }

    /**
     * 将已扫描文件写入新归档并检查源文件变化
     *
     * @param directory 实例目录
     * @param archive   归档路径
     * @param entries   文件快照
     * @param manifest  JSON 清单
     * @param progress  已处理字节回调
     */
    public void pack(Path directory, Path archive, List<Entry> entries, String manifest, LongConsumer progress) throws IOException {
        paths.check(archive);
        long processed = 0;
        try (var output = new ZipArchiveOutputStream(Files.newOutputStream(archive, StandardOpenOption.CREATE_NEW))) {
            byte[] buffer = new byte[65536];
            for (Entry source : entries) {
                interrupted();
                Path path = paths.check(directory.resolve(source.name()));
                ZipArchiveEntry entry = new ZipArchiveEntry("files/" + source.name() + (source.directory() ? "/" : ""));
                if (!source.directory() && Files.isExecutable(path)) entry.setUnixMode(33261);
                output.putArchiveEntry(entry);
                if (!source.directory()) {
                    try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                        int length;
                        while ((length = input.read(buffer)) != -1) {
                            interrupted();
                            output.write(buffer, 0, length);
                            processed += length;
                            if (processed > limits.getMaxBytes()) throw new IOException("源文件写入期间超过大小上限");
                            progress.accept(processed);
                        }
                    }
                }
                output.closeArchiveEntry();
            }
            output.putArchiveEntry(new ZipArchiveEntry("manifest.json"));
            output.write(manifest.getBytes(StandardCharsets.UTF_8));
            output.closeArchiveEntry();
        }
        var after = scan(directory);
        if (!entries.equals(after)) {
            var afterSet = new HashSet<>(after);
            var changed = entries.stream().filter(entry -> !afterSet.contains(entry)).findFirst();
            throw new IOException("备份期间实例文件发生变化: " + changed.map(Entry::name).orElse("新增文件"));
        }
    }

    /**
     * 完整读取并校验归档, 可选择写入新恢复目录
     *
     * @param archive      归档路径
     * @param target       恢复目录, 仅校验时为空
     * @param manifest     预期清单
     * @param originalSize 预期字节数
     * @param fileCount    预期普通文件数
     * @param progress     字节回调
     */
    public void read(Path archive, Path target, String manifest, long originalSize, long fileCount, LongConsumer progress) throws IOException {
        paths.check(archive);
        if (!Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS)) throw new IOException("备份归档不存在");
        if (target != null) {
            paths.check(target);
            Files.createDirectory(target);
        }
        Set<String> names = new HashSet<>();
        java.util.Map<String, String> spellings = new java.util.HashMap<>();
        java.util.Map<String, Boolean> directoryKinds = new java.util.HashMap<>();
        long total = 0;
        long files = 0;
        boolean foundManifest = false;
        try (ZipFile zip = ZipFile.builder().setPath(archive).get()) {
            var entries = zip.getEntries();
            long count = 0;
            byte[] buffer = new byte[65536];
            while (entries.hasMoreElements()) {
                interrupted();
                ZipArchiveEntry entry = entries.nextElement();
                if (++count > (long) limits.getMaxEntries() + 1) throw new IOException("归档条目数量超过上限");
                String name = entry.getName();
                validateName(name);
                String s = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
                String key = s.toLowerCase(Locale.ROOT);
                if (!names.add(key)) throw new IOException("归档存在重复或大小写冲突的条目");
                String[] parts = s.split("/");
                String prefix = "";
                for (int index = 0; index < parts.length; index++) {
                    prefix = prefix.isEmpty() ? parts[index] : prefix + "/" + parts[index];
                    String prefixKey = prefix.toLowerCase(Locale.ROOT);
                    String previous = spellings.putIfAbsent(prefixKey, prefix);
                    boolean directory = index < parts.length - 1 || entry.isDirectory();
                    Boolean previousKind = directoryKinds.putIfAbsent(prefixKey, directory);
                    if (previous != null && !previous.equals(prefix) || previousKind != null && previousKind != directory) {
                        throw new IOException("归档路径大小写或文件类型冲突");
                    }
                }
                int type = entry.getUnixMode() & 61440;
                if (entry.isUnixSymlink() || (type != 0 && type != 32768 && type != 16384) || !zip.canReadEntryData(entry)) {
                    throw new IOException("归档包含不支持的条目");
                }
                if ("manifest.json".equals(name)) {
                    if (entry.isDirectory() || entry.getSize() < 0 || entry.getSize() > MAX_MANIFEST_BYTES) throw new IOException("备份清单大小无效");
                    try (InputStream input = zip.getInputStream(entry)) {
                        byte[] bytes = input.readNBytes(MAX_MANIFEST_BYTES + 1);
                        if (bytes.length > MAX_MANIFEST_BYTES || !manifest.equals(new String(bytes, StandardCharsets.UTF_8))) throw new IOException("备份清单不匹配");
                    }
                    foundManifest = true;
                    continue;
                }
                String relative = name.substring("files/".length());
                Path destination = target == null ? null : paths.check(target.resolve(relative));
                if (entry.isDirectory()) {
                    if (destination != null) paths.createDirectory(destination);
                    continue;
                }
                if (entry.getSize() < 0 || entry.getSize() > originalSize - total) throw new IOException("归档文件大小无效");
                if (destination != null) paths.createDirectory(destination.getParent());
                CRC32 crc = new CRC32();
                long bytes = 0;
                try (InputStream input = zip.getInputStream(entry);
                     OutputStream output = destination == null ? OutputStream.nullOutputStream()
                             : Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW)) {
                    int length;
                    while ((length = input.read(buffer)) != -1) {
                        interrupted();
                        total += length;
                        bytes += length;
                        if (total > originalSize || total > limits.getMaxBytes() || bytes > entry.getSize()) throw new IOException("归档展开大小超过上限");
                        crc.update(buffer, 0, length);
                        output.write(buffer, 0, length);
                        progress.accept(total);
                    }
                }
                if (bytes != entry.getSize() || crc.getValue() != entry.getCrc()) throw new IOException("备份文件内容校验失败");
                if (destination != null && (entry.getUnixMode() & 64) != 0 && Files.getFileStore(destination).supportsFileAttributeView("posix")) {
                    var permissions = Files.getPosixFilePermissions(destination);
                    permissions.add(PosixFilePermission.OWNER_EXECUTE);
                    Files.setPosixFilePermissions(destination, permissions);
                }
                files++;
            }
        }
        if (!foundManifest || total != originalSize || files != fileCount) throw new IOException("备份文件清单不完整");
    }

    /**
     * 校验可移植归档名称和私有目录边界
     *
     * @param name 条目名称
     */
    private void validateName(String name) throws IOException {
        if (name == null || name.contains("\\") || name.contains(":")) throw new IOException("归档条目名称无效");
        if ("manifest.json".equals(name)) return;
        if (!name.startsWith("files/") || "files/".equals(name)) throw new IOException("归档目录结构无效");
        String relative = name.substring(6);
        for (String part : relative.split("/")) {
            if (part.isEmpty() || "..".equals(part) || part.endsWith(".") || part.endsWith(" ")
                    || part.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?")
                    || part.matches(".*[<>\"|?*\\p{Cntrl}].*")) throw new IOException("归档条目路径无效");
        }
        if (".minehub".equalsIgnoreCase(relative.split("/")[0])) throw new IOException("归档包含私有运行信息");
    }

    /** 检查任务是否正在关闭 */
    private void interrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("备份任务被中断");
    }

    /**
     * 保存源文件属性快照
     *
     * @param name         相对路径
     * @param directory    是否目录
     * @param size         文件大小
     * @param modifiedTime 修改时间
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    public record Entry(String name, boolean directory, long size, long modifiedTime) {}
}
