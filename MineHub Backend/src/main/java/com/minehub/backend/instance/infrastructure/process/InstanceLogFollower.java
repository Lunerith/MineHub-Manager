package com.minehub.backend.instance.infrastructure.process;

import static com.minehub.agent.protocol.AgentProtocol.LOG_UNCERTAIN;
import static com.minehub.agent.protocol.AgentProtocol.LOG_UNKNOWN;

import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.port.InstanceLogSink;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchEvent;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 在恢复连接后读取本次服务端日志并跟踪新增内容
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Component
@RequiredArgsConstructor
public class InstanceLogFollower {

    private static final int HISTORY_LIMIT = 500;
    private static final int HISTORY_BYTES = 4 * 1024 * 1024;
    private static final int LINE_BYTES = 65536;
    private static final int CHECKPOINT_BYTES = 4096;
    private static final String WAIT_ORIGIN = "[MineHub] 等待确认本次运行的日志文件, 历史日志暂不可用";
    private static final String WAIT_FILE = "[MineHub] 等待本次运行的日志文件";
    private final MineHubProperties properties;
    private final InstanceRunFiles runFiles;
    private final InstanceLogSink logs;
    private final Map<Long, Follow> followers = new ConcurrentHashMap<>();

    /**
     * 开始读取某次运行的日志
     *
     * @param id    实例 ID
     * @param runId 运行标识
     */
    public synchronized void start(Long id, String runId) {
        stop(id);
        Follow next = new Follow(id, runId);
        followers.put(id, next);
        next.thread = Thread.ofVirtual().name("instance-log-" + id).start(() -> follow(next));
    }

    /**
     * 停止指定实例的文件日志读取
     *
     * @param id 实例 ID
     */
    public synchronized void stop(Long id) {
        Follow current = followers.remove(id);
        if (current != null && current.thread != null) {
            current.thread.interrupt();
            if (Thread.currentThread() != current.thread) {
                try { current.thread.join(1000); }
                catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            }
        }
    }

    /** 后端关闭时停止文件读取 */
    @PreDestroy
    public void shutdown() { for (Long id : followers.keySet()) stop(id); }

    /**
     * 等待来源确认并持续监听日志目录
     *
     * @param follow 当前读取任务
     */
    private void follow(Follow follow) {
        Path root = properties.getDataDirectory();
        Path instance = root.resolve(InstanceConstants.DIRECTORY).resolve(follow.id.toString());
        Path directory = instance.resolve("logs");
        String waiting = null;
        boolean uncertain = false;
        boolean errorNotified = false;
        try {
            while (active(follow)) {
                try {
                    var generation = runFiles.readLogGeneration(root, follow.id, follow.runId);
                    if (generation.isEmpty() || generation.get().equals(LOG_UNKNOWN)) {
                        if (!WAIT_ORIGIN.equals(waiting)) setWaiting(follow, WAIT_ORIGIN);
                        waiting = WAIT_ORIGIN;
                        Thread.sleep(250);
                        continue;
                    }
                    if (generation.get().equals(LOG_UNCERTAIN) && !uncertain) {
                        warn(follow, "[MineHub] 无法确认离线期间日志连续性, 日志可能不连续");
                        uncertain = true;
                    }
                    if (WAIT_ORIGIN.equals(waiting)) {
                        clearWaiting(follow, WAIT_ORIGIN);
                        waiting = null;
                    }
                    if (!validDirectory(instance, directory)) {
                        if (!WAIT_FILE.equals(waiting)) setWaiting(follow, WAIT_FILE);
                        waiting = WAIT_FILE;
                        Thread.sleep(250);
                        continue;
                    }
                    waiting = null;
                    try (WatchService watch = FileSystems.getDefault().newWatchService()) {
                        directory.register(watch, StandardWatchEventKinds.ENTRY_CREATE,
                                StandardWatchEventKinds.ENTRY_DELETE, StandardWatchEventKinds.ENTRY_MODIFY);
                        readDirectory(follow, instance, directory, watch);
                    }
                } catch (IOException | SecurityException exception) {
                    if (!errorNotified) {
                        warn(follow, "[MineHub] 日志读取或监听失败, 日志可能不连续");
                        log.warn("实例文件日志读取失败, 实例 ID: {}", follow.id, exception);
                        errorNotified = true;
                    }
                    waiting = "error";
                    Thread.sleep(1000);
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            followers.remove(follow.id, follow);
        }
    }

    /**
     * 监听目录并按文件身份重新打开日志
     *
     * @param follow    当前读取任务
     * @param instance  实例目录
     * @param directory 日志目录
     * @param watch     已注册的目录监听
     */
    private void readDirectory(Follow follow, Path instance, Path directory, WatchService watch) throws IOException, InterruptedException {
        Path file = directory.resolve("latest.log");
        boolean initial = true;
        boolean waiting = false;
        while (active(follow)) {
            if (!validDirectory(instance, directory)) return;
            BasicFileAttributes attributes;
            try { attributes = safeAttributes(instance, file); }
            catch (NoSuchFileException exception) {
                if (!waiting) setWaiting(follow, WAIT_FILE);
                waiting = true;
                WatchKey key = watch.poll(250, TimeUnit.MILLISECONDS);
                if (key != null) {
                    if (key.pollEvents().stream().anyMatch(event -> event.kind() == StandardWatchEventKinds.OVERFLOW)) {
                        warn(follow, "[MineHub] 日志目录监听溢出, 日志可能不连续");
                    }
                    if (!key.reset()) {
                        warn(follow, "[MineHub] 日志目录监听已失效, 日志可能不连续");
                        return;
                    }
                }
                continue;
            }
            waiting = false;
            clearWaiting(follow, WAIT_FILE);
            if (attributes.fileKey() == null && initial) warn(follow, "[MineHub] 无法确认日志文件身份, 日志可能不连续");
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                Snapshot snapshot = snapshot(channel);
                BasicFileAttributes after = safeAttributes(instance, file);
                if (changed(attributes, after) || channel.size() < snapshot.position()) {
                    warn(follow, "[MineHub] 读取历史时日志文件已变化, 正在重新同步");
                    initial = false;
                    continue;
                }
                if (snapshot.truncated()) warn(follow, "[MineHub] 日志历史超过读取上限, 已截断");
                for (String line : snapshot.lines()) emit(follow, line);
                initial = false;
                tail(follow, instance, file, attributes, channel, snapshot.position(), snapshot.discardPartial(), watch);
            }
        }
    }

    /**
     * 从快照末尾读取有限历史并确定完整行之后的偏移
     *
     * @param channel 日志文件
     */
    private Snapshot snapshot(FileChannel channel) throws IOException {
        long size = channel.size();
        long start = Math.max(0, size - HISTORY_BYTES);
        ByteBuffer buffer = ByteBuffer.allocate((int) (size - start));
        channel.position(start);
        while (buffer.hasRemaining() && channel.read(buffer) > 0) { }
        byte[] bytes = Arrays.copyOf(buffer.array(), buffer.position());
        int begin = 0;
        if (start > 0) {
            while (begin < bytes.length && bytes[begin] != '\n') begin++;
            if (begin < bytes.length) begin++;
        }
        ArrayDeque<String> lines = new ArrayDeque<>();
        boolean truncated = start > 0;
        int lineStart = begin;
        long position = start + begin;
        for (int index = begin; index < bytes.length; index++) {
            if (bytes[index] != '\n') continue;
            int length = index - lineStart;
            if (length > LINE_BYTES) { length = LINE_BYTES; truncated = true; }
            String line = new String(bytes, lineStart, length, StandardCharsets.UTF_8);
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            lines.addLast(line);
            if (lines.size() > HISTORY_LIMIT) lines.removeFirst();
            lineStart = index + 1;
            position = start + lineStart;
        }
        boolean discardPartial = start > 0 && begin == bytes.length && (bytes.length == 0 || bytes[bytes.length - 1] != '\n');
        return new Snapshot(java.util.List.copyOf(lines), position, truncated, discardPartial);
    }

    /**
     * 从快照偏移继续读取, 检测替换, 缩短和监听溢出
     *
     * @param follow         当前读取任务
     * @param instance       实例目录
     * @param file           日志文件
     * @param attributes     初始文件属性
     * @param channel        已打开文件
     * @param position       快照后的字节偏移
     * @param discardPartial 是否丢弃超出上限的未完成行
     * @param watch          目录监听
     */
    private void tail(Follow follow, Path instance, Path file, BasicFileAttributes attributes, FileChannel channel,
                      long position, boolean discardPartial, WatchService watch) throws IOException, InterruptedException {
        Utf8LineBuffer lines = new Utf8LineBuffer(LINE_BYTES, discardPartial, text -> emit(follow, text),
                () -> warn(follow, "[MineHub] 日志行过长, 已截断"));
        byte[] checkpoint = checkpoint(channel, position);
        ByteBuffer buffer = ByteBuffer.allocate(8192);
        while (active(follow)) {
            WatchKey key = watch.poll(250, TimeUnit.MILLISECONDS);
            if (key != null) {
                boolean replaced = requiresResync(key.pollEvents());
                if (!key.reset() || replaced) {
                    warn(follow, "[MineHub] 日志文件已变化或监听溢出, 日志可能不连续");
                    return;
                }
            }
            BasicFileAttributes current;
            try { current = safeAttributes(instance, file); }
            catch (NoSuchFileException exception) {
                warn(follow, "[MineHub] 日志文件已消失, 日志可能不连续");
                return;
            }
            if (changed(attributes, current) || channel.size() < position || !Arrays.equals(checkpoint, checkpoint(channel, position))) {
                warn(follow, "[MineHub] 日志文件已替换或截断, 日志可能不连续");
                return;
            }
            channel.position(position);
            int count;
            while ((count = channel.read(buffer)) > 0) {
                position += count;
                buffer.flip();
                lines.append(buffer);
                buffer.clear();
            }
            checkpoint = checkpoint(channel, position);
        }
    }

    /**
     * 读取偏移前的有限字节以发现文件被截断后重新写入
     *
     * @param channel  日志文件
     * @param position 当前偏移
     */
    private byte[] checkpoint(FileChannel channel, long position) throws IOException {
        int length = (int) Math.min(position, CHECKPOINT_BYTES);
        ByteBuffer buffer = ByteBuffer.allocate(length);
        channel.position(position - length);
        while (buffer.hasRemaining() && channel.read(buffer) > 0) { }
        return Arrays.copyOf(buffer.array(), buffer.position());
    }

    /**
     * 校验日志目录未通过链接越出实例目录
     *
     * @param instance 实例目录
     * @param logs     日志目录
     */
    private boolean validDirectory(Path instance, Path logs) throws IOException {
        try {
            BasicFileAttributes attributes = Files.readAttributes(logs, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || attributes.isOther() || !attributes.isDirectory()
                    || !logs.toRealPath().startsWith(instance.toRealPath())) throw new IOException("日志目录无效");
            return true;
        } catch (NoSuchFileException exception) { return false; }
    }

    /**
     * 校验日志文件类型和实例目录边界
     *
     * @param instance 实例目录
     * @param file     日志文件
     */
    private BasicFileAttributes safeAttributes(Path instance, Path file) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || attributes.isOther() || !attributes.isRegularFile()
                || !file.toRealPath().startsWith(instance.toRealPath())) throw new IOException("日志文件无效");
        return attributes;
    }

    /**
     * 根据可用的文件标识判断文件是否被替换
     *
     * @param first  原始属性
     * @param second 当前属性
     */
    private boolean changed(BasicFileAttributes first, BasicFileAttributes second) {
        return first.fileKey() != null && second.fileKey() != null && !first.fileKey().equals(second.fileKey());
    }

    /**
     * 判断目录事件是否要求重新同步日志
     *
     * @param events 目录事件
     */
    static boolean requiresResync(java.util.List<WatchEvent<?>> events) {
        for (WatchEvent<?> event : events) {
            if (event.kind() == StandardWatchEventKinds.OVERFLOW) return true;
            if ((event.kind() == StandardWatchEventKinds.ENTRY_CREATE || event.kind() == StandardWatchEventKinds.ENTRY_DELETE)
                    && Path.of("latest.log").equals(event.context())) return true;
        }
        return false;
    }

    /**
     * 判断任务是否仍为当前读取任务
     *
     * @param follow 当前任务
     */
    private boolean active(Follow follow) { return !Thread.currentThread().isInterrupted() && followers.get(follow.id) == follow; }

    /**
     * 向当前任务对应的实例追加日志
     *
     * @param follow 当前任务
     * @param line   日志内容
     */
    private void emit(Follow follow, String line) { if (active(follow)) logs.append(follow.id, line); }

    /**
     * 保存连续性提示并追加到日志流
     *
     * @param follow 当前任务
     * @param notice 提示内容
     */
    private void warn(Follow follow, String notice) {
        if (!active(follow)) return;
        logs.setNotice(follow.id, notice);
        logs.append(follow.id, notice);
    }

    /**
     * 显示临时等待提示
     *
     * @param follow 当前任务
     * @param notice 提示内容
     */
    private void setWaiting(Follow follow, String notice) { if (active(follow)) logs.setWaiting(follow.id, notice); }

    /**
     * 清除临时等待提示
     *
     * @param follow 当前任务
     * @param notice 预期提示
     */
    private void clearWaiting(Follow follow, String notice) { if (active(follow)) logs.clearWaiting(follow.id, notice); }

    /**
     * 保存读取任务和线程
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    private static final class Follow {
        private final Long id;
        private final String runId;
        private volatile Thread thread;

        /**
         * 创建本次运行的日志跟踪任务
         *
         * @param id    实例 ID
         * @param runId 运行标识
         */
        private Follow(Long id, String runId) { this.id = id; this.runId = runId; }
    }

    /**
     * 保存历史日志快照及后续偏移
     *
     * @param lines          最近的完整日志行
     * @param position       完整行之后的字节偏移
     * @param truncated      是否触及读取上限
     * @param discardPartial 是否丢弃超出上限的未完成行
     *
     * @author Lunerith
     * @since 1.0.0-SNAPSHOT
     */
    private record Snapshot(java.util.List<String> lines, long position, boolean truncated, boolean discardPartial) { }
}
