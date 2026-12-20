package com.minehub.backend.instance.infrastructure.process;

import com.minehub.backend.instance.infrastructure.process.model.RunInformation;

import static com.minehub.agent.protocol.AgentProtocol.PROCESS_OUTPUT;
import static com.minehub.agent.protocol.AgentProtocol.LOG_GENERATION;
import static com.minehub.agent.protocol.AgentProtocol.LOG_CURRENT;
import static com.minehub.agent.protocol.AgentProtocol.LOG_UNCERTAIN;
import static com.minehub.agent.protocol.AgentProtocol.LOG_UNKNOWN;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.RUN_ID;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.RUN_ROOT;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.RUNS;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.existsChecked;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.privateDirectory;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.resolveRunDirectory;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.restrict;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.verify;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.verifyChild;
import static com.minehub.backend.instance.infrastructure.process.PrivateRunPaths.writeNewPrivate;

import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Properties;
import java.util.Optional;
import java.util.UUID;

/**
 * 创建和读取实例运行目录中的凭据与进程信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
public class InstanceRunFiles {

    private static final String CREDENTIAL = "credential";
    private static final String ACTIVE = "active";
    private static final String INFORMATION = "process.properties";
    private static final String CLOSED = "closed";
    private static final int CREDENTIAL_SIZE = 32;
    private static final int MAX_INFORMATION_SIZE = 4096;
    private final SecureRandom random = new SecureRandom();

    /**
     * 为新进程创建独立运行目录, 不覆盖已有运行信息
     *
     * @param root 数据根目录
     * @param id   实例 ID
     * @return     新运行目录
     * @throws IOException 路径或权限不安全, 或文件创建失败
     */
    public Path create(Path root, Long id) throws IOException {
        if (id == null || id <= 0) throw new IOException("实例 ID 无效");
        Path instance = PathUtils.createDirectories(root, root.resolve(InstanceConstants.DIRECTORY).resolve(id.toString()));
        Path privateRoot = privateDirectory(instance, instance.resolve(RUN_ROOT));
        Path runs = privateDirectory(privateRoot, privateRoot.resolve(RUNS));
        String runId = UUID.randomUUID().toString();
        Path directory = runs.resolve(runId);
        Files.createDirectory(directory);
        restrict(directory, true);
        verify(directory, true);
        if (!Files.getOwner(privateRoot, LinkOption.NOFOLLOW_LINKS).equals(Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS))
                || !Files.getOwner(runs, LinkOption.NOFOLLOW_LINKS).equals(Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("实例运行目录所有者不一致");
        }

        byte[] credential = new byte[CREDENTIAL_SIZE];
        random.nextBytes(credential);
        writeNewPrivate(directory.resolve(CREDENTIAL), credential);
        writeNewPrivate(directory.resolve(RUN_ID), runId.getBytes(StandardCharsets.UTF_8));
        writeNewPrivate(directory.resolve(PROCESS_OUTPUT), new byte[0]);
        return directory;
    }

    /**
     * 在启动进程前占用实例运行标记, 已有标记时不覆盖
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 运行标识
     * @throws IOException 运行标识无效或已有运行标记
     */
    public void claimActive(Path root, Long id, String runId) throws IOException {
        Path directory = resolveRunDirectory(root, id, runId);
        Path privateRoot = directory.getParent().getParent();
        writeNewPrivate(privateRoot.resolve(ACTIVE), runId.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 读取运行标记, 文件损坏或权限无效时拒绝当作未运行
     *
     * @param root 数据根目录
     * @param id   实例 ID
     * @return     运行标识, 没有运行标记时为空
     * @throws IOException 路径, 权限或标记内容无效
     */
    public Optional<String> readActive(Path root, Long id) throws IOException {
        if (id == null || id <= 0) throw new IOException("实例 ID 无效");
        Path base = root.toAbsolutePath().normalize();
        Path instance = base.resolve(InstanceConstants.DIRECTORY).resolve(id.toString());
        Path current = base;
        for (Path part : base.relativize(instance)) {
            current = current.resolve(part);
            if (!existsChecked(current)) return Optional.empty();
            if (Files.isSymbolicLink(current) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)
                    || Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther()) {
                throw new IOException("实例路径无效");
            }
        }
        if (!PathUtils.contains(base, instance)) throw new IOException("实例路径越界");
        Path privateRoot = instance.resolve(RUN_ROOT);
        if (!existsChecked(privateRoot)) return Optional.empty();
        verify(privateRoot, true);
        if (!privateRoot.toRealPath().startsWith(instance.toRealPath())) throw new IOException("实例运行目录越界");
        Path active = privateRoot.resolve(ACTIVE);
        if (!existsChecked(active)) return Optional.empty();
        verifyChild(privateRoot, active);
        if (Files.size(active) != 36) throw new IOException("实例运行标记无效");
        String runId;
        try (InputStream input = Files.newInputStream(active, LinkOption.NOFOLLOW_LINKS)) {
            runId = new String(input.readNBytes(128), StandardCharsets.UTF_8);
        }
        resolveRunDirectory(root, id, runId);
        return Optional.of(runId);
    }



    /**
     * 在调用方确认原进程已退出后删除匹配的运行标记
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 预期的运行标识
     * @throws IOException 运行标记不存在, 不匹配或无法安全删除
     */
    public void releaseActive(Path root, Long id, String runId) throws IOException {
        String current = readActive(root, id).orElseThrow(() -> new IOException("实例运行标记不存在"));
        if (!current.equals(runId)) throw new IOException("实例运行标记已改变");
        Path directory = resolveRunDirectory(root, id, runId);
        Path closed = directory.resolve(CLOSED);
        if (!existsChecked(closed)) writeNewPrivate(closed, new byte[0]);
        else verifyChild(directory, closed);
        Files.delete(directory.getParent().getParent().resolve(ACTIVE));
    }

    /**
     * 清理已确认结束的历史运行输出
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 当前已占用的运行标识
     * @throws IOException 标记或运行路径无效
     */
    public void clearClosedOutputs(Path root, Long id, String runId) throws IOException {
        if (!readActive(root, id).filter(runId::equals).isPresent()) throw new IOException("当前运行标记不匹配");
        Path current = resolveRunDirectory(root, id, runId);
        try (var entries = Files.list(current.getParent())) {
            for (Path entry : entries.toList()) {
                String previous = entry.getFileName().toString();
                if (previous.equals(runId)) continue;
                try {
                    if (!UUID.fromString(previous).toString().equals(previous)) continue;
                } catch (IllegalArgumentException ignored) { continue; }
                Path directory = resolveRunDirectory(root, id, previous);
                Path closed = directory.resolve(CLOSED);
                if (!existsChecked(closed)) continue;
                verifyChild(directory, closed);
                Path output = directory.resolve(PROCESS_OUTPUT);
                if (!existsChecked(output)) continue;
                verifyChild(directory, output);
                Files.delete(output);
            }
        }
    }

    /**
     * 读取受保护的运行凭据
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 运行标识
     * @return      本次运行的随机凭据
     * @throws IOException 文件或权限无效
     */
    public byte[] readCredential(Path root, Long id, String runId) throws IOException {
        Path directory = resolveRunDirectory(root, id, runId);
        Path file = directory.resolve(CREDENTIAL);
        verifyChild(directory, file);
        if (Files.size(file) != CREDENTIAL_SIZE) throw new IOException("实例运行凭据无效");
        byte[] credential = Files.readAllBytes(file);
        if (credential.length != CREDENTIAL_SIZE) throw new IOException("实例运行凭据无效");
        return credential;
    }

    /**
     * 读取私有进程输出文件末尾的有限字节
     *
     * @param root    数据根目录
     * @param id      实例 ID
     * @param runId   运行标识
     * @param maximum 最大字节数
     * @return        文件末尾字节
     * @throws IOException 文件或权限无效
     */
    public byte[] readOutputTail(Path root, Long id, String runId, int maximum) throws IOException {
        if (maximum < 1 || maximum > 65536) throw new IOException("输出读取长度无效");
        Path directory = resolveRunDirectory(root, id, runId);
        Path file = directory.resolve(PROCESS_OUTPUT);
        verifyChild(directory, file);
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            long size = channel.size();
            ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(size, maximum));
            channel.position(size - buffer.capacity());
            while (buffer.hasRemaining() && channel.read(buffer) > 0) { }
            return java.util.Arrays.copyOf(buffer.array(), buffer.position());
        }
    }

    /**
     * 读取 Agent 记录的本次运行日志来源
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 运行标识
     * @return      日志来源标记, 尚不可确认时为空
     * @throws IOException 文件或权限无效
     */
    public Optional<String> readLogGeneration(Path root, Long id, String runId) throws IOException {
        Path directory = resolveRunDirectory(root, id, runId);
        Path file = directory.resolve(LOG_GENERATION);
        if (!existsChecked(file)) return Optional.empty();
        verifyChild(directory, file);
        if (Files.size(file) > 64) throw new IOException("日志来源标记无效");
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            String value = new String(input.readNBytes(65), StandardCharsets.UTF_8).trim();
            if (!value.equals(LOG_CURRENT) && !value.equals(LOG_UNCERTAIN) && !value.equals(LOG_UNKNOWN)) {
                throw new IOException("日志来源标记无效");
            }
            return Optional.of(value);
        }
    }



    /**
     * 原子保存进程身份信息
     *
     * @param root        数据根目录
     * @param id          实例 ID
     * @param information 运行信息
     * @throws IOException 文件或权限无效
     */
    public void writeInformation(Path root, Long id, RunInformation information) throws IOException {
        if (information == null) throw new IOException("实例运行信息无效");
        Path directory = resolveRunDirectory(root, id, information.runId());
        if (!directory.getFileName().toString().equals(information.runId()) || information.pid() <= 0
                || information.start() == null || information.port() < 1 || information.port() > 65535) {
            throw new IOException("实例运行信息无效");
        }
        String content = "runId=" + information.runId() + "\npid=" + information.pid()
                + "\nstart=" + information.start() + "\nport=" + information.port() + "\n";
        Path temporary = directory.resolve(".process-" + UUID.randomUUID() + ".tmp");
        try {
            writeNewPrivate(temporary, content.getBytes(StandardCharsets.UTF_8));
            Files.move(temporary, directory.resolve(INFORMATION), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * 读取并校验进程身份信息
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 运行标识
     * @return      进程身份信息
     * @throws IOException 文件或内容无效
     */
    public RunInformation readInformation(Path root, Long id, String runId) throws IOException {
        Path directory = resolveRunDirectory(root, id, runId);
        Path file = directory.resolve(INFORMATION);
        verifyChild(directory, file);
        if (Files.size(file) > MAX_INFORMATION_SIZE) throw new IOException("实例运行信息过大");
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) { properties.load(input); }
        try {
            String storedRunId = properties.getProperty("runId");
            long pid = Long.parseLong(properties.getProperty("pid"));
            Instant start = Instant.parse(properties.getProperty("start"));
            int port = Integer.parseInt(properties.getProperty("port"));
            if (!directory.getFileName().toString().equals(storedRunId) || pid <= 0 || port < 1 || port > 65535) {
                throw new IOException("实例运行信息无效");
            }
            return new RunInformation(storedRunId, pid, start, port);
        } catch (NumberFormatException | DateTimeParseException | NullPointerException exception) {
            throw new IOException("实例运行信息无效", exception);
        }
    }

    /**
     * 读取可能尚未创建的进程身份信息
     *
     * @param root  数据根目录
     * @param id    实例 ID
     * @param runId 运行标识
     * @return      进程信息, 文件不存在时为空
     * @throws IOException 路径或文件无效
     */
    public Optional<RunInformation> findInformation(Path root, Long id, String runId) throws IOException {
        Path directory = resolveRunDirectory(root, id, runId);
        if (!existsChecked(directory.resolve(INFORMATION))) return Optional.empty();
        return Optional.of(readInformation(root, id, runId));
    }













}
