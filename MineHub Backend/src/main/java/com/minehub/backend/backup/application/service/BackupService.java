package com.minehub.backend.backup.application.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.minehub.backend.backup.application.model.BackupManifest;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupEntity;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupTaskEntity;
import com.minehub.backend.backup.infrastructure.persistence.mapper.BackupMapper;
import com.minehub.backend.backup.infrastructure.persistence.mapper.BackupTaskMapper;
import com.minehub.backend.backup.infrastructure.storage.BackupArchive;
import com.minehub.backend.backup.infrastructure.storage.BackupFiles;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.utils.FileUtils;
import com.minehub.backend.common.infrastructure.utils.HashUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceRunProtection;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceLogFollower;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.instance.infrastructure.utils.InstanceSettings;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;

/**
 * 协调独立备份模块的异步归档, 完整恢复与重启回滚
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Service
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class BackupService implements ApplicationRunner {

    private final BackupMapper backups;
    private final BackupTaskMapper tasks;
    private final InstanceMapper instances;
    private final JavaRuntimeMapper runtimes;
    private final CoreService cores;
    private final JavaRuntimeInstaller installer;
    private final MineHubProperties properties;
    private final BackupFiles paths;
    private final BackupArchive archives;
    private final BackupGuard guard;
    private final InstanceOperationLocks locks;
    private final InstanceReferences references;
    private final InstanceRunProtection protection;
    private final InstanceStateService states;
    private final AgentSessionService sessions;
    private final InstanceLogService logs;
    private final InstanceLogFollower follower;
    private final InstanceConfigFiles configs;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;
    private final org.springframework.beans.factory.ObjectProvider<org.springframework.boot.info.BuildProperties> buildProperties;
    private final Object admission = new Object();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16), Thread.ofPlatform().name("minehub-backup-", 0).factory());

    /**
     * 接收备份请求并持久化实例占用
     *
     * @param instanceId 实例 ID
     * @param remark     备份备注
     */
    public BackupTaskEntity create(Long instanceId, String remark) throws IOException {
        synchronized (admission) {
            synchronized (locks.forInstance(instanceId)) {
                locks.requireAvailable(instanceId);
                InstanceEntity instance = requireStopped(instanceId);
                synchronized (references) {
                    BackupTaskEntity task = newTask(instance, IdWorker.getId(), "backup");
                    transactions.executeWithoutResult(status -> requireOne(tasks.insert(task)));
                    submit(task, () -> backup(task, remark));
                    return task;
                }
            }
        }
    }

    /**
     * 接收同实例恢复请求
     *
     * @param instanceId 实例 ID
     * @param backupId   备份 ID
     */
    public BackupTaskEntity restore(Long instanceId, Long backupId) throws IOException {
        synchronized (admission) {
            synchronized (locks.forInstance(instanceId)) {
                locks.requireAvailable(instanceId);
                InstanceEntity instance = requireStopped(instanceId);
                BackupEntity backup = requireBackup(backupId);
                if (!instanceId.equals(backup.getInstanceId())) throw new BusinessException(ResultCode.BAD_REQUEST, "备份不属于该实例");
                guard.requireBackupRestorable(backupId);
                synchronized (references) {
                    BackupManifest manifest = manifest(backup);
                    verifyResources(manifest);
                    BackupTaskEntity task = newTask(instance, backupId, "restore");
                    task.setCoreId(manifest.instance().getCoreId());
                    task.setJavaId(manifest.instance().getJavaId());
                    transactions.executeWithoutResult(status -> requireOne(tasks.insert(task)));
                    submit(task, () -> restoreFiles(task, backup));
                    return task;
                }
            }
        }
    }

    /**
     * 查询备份列表, 包括原实例已删除的记录
     *
     * @param instanceId 实例筛选, 为空时查询全部
     * @param page       页码
     * @param size       每页数量
     */
    public List<BackupEntity> list(Long instanceId, int page, int size) {
        if (page < 1 || page > 1000000 || size < 1 || size > 100) throw new BusinessException(ResultCode.BAD_REQUEST, "分页参数无效");
        return backups.selectList(Wrappers.<BackupEntity>lambdaQuery()
                .eq(instanceId != null, BackupEntity::getInstanceId, instanceId)
                .orderByDesc(BackupEntity::getCreateTime, BackupEntity::getId)
                .last("LIMIT " + size + " OFFSET " + ((long) (page - 1) * size)));
    }

    /**
     * 查询任务的持久化进度与结果
     *
     * @param id 任务 ID
     */
    public BackupTaskEntity task(Long id) {
        BackupTaskEntity task = tasks.selectById(id);
        if (task == null) throw new BusinessException(ResultCode.NOT_FOUND, "备份任务不存在");
        return task;
    }

    /**
     * 在人工修复文件访问等问题后重新尝试中断恢复
     *
     * @param id 被阻塞的任务 ID
     */
    public BackupTaskEntity retryRecovery(Long id) {
        synchronized (admission) {
            BackupTaskEntity task = task(id);
            if (!"blocked".equals(task.getStatus())) throw new BusinessException(ResultCode.CONFLICT, "任务不处于需要人工处理的状态");
            task.setStatus("recovering");
            persist(task);
            try { executor.execute(() -> recoverTask(task, new IOException("用户请求重新检查中断任务"))); }
            catch (RejectedExecutionException exception) {
                task.setStatus("blocked");
                persist(task);
                throw new BusinessException(ResultCode.CONFLICT, "任务队列已满或正在关闭");
            }
            return task;
        }
    }

    /**
     * 在持有读取占用期间输出备份文件
     *
     * @param id     备份 ID
     * @param output HTTP 输出流
     */
    public void download(Long id, OutputStream output) throws IOException {
        Path archive;
        synchronized (admission) {
            BackupEntity backup = requireBackup(id);
            archive = paths.archive(backup.getInstanceId(), id);
            if (!Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS)) throw new BusinessException(ResultCode.NOT_FOUND, "备份文件不存在");
            guard.acquireDownload(id);
        }
        try { Files.copy(archive, output); }
        finally { guard.releaseDownload(id); }
    }

    /**
     * 通过可恢复任务删除归档, 不影响实例数据
     *
     * @param id 备份 ID
     */
    public void delete(Long id) throws IOException {
        synchronized (admission) {
            BackupEntity backup = requireBackup(id);
            guard.requireBackupUnused(id);
            synchronized (locks.forInstance(backup.getInstanceId())) {
                locks.requireAvailable(backup.getInstanceId());
                BackupTaskEntity task = BackupTaskEntity.builder().id(IdWorker.getId()).instanceId(backup.getInstanceId())
                        .backupId(id).coreId(backup.getCoreId()).javaId(backup.getJavaId()).type("delete")
                        .status("running").phase("deleting").processedBytes(0L).totalBytes(0L).build();
                transactions.executeWithoutResult(status -> requireOne(tasks.insert(task)));
                try {
                    Path archive = paths.archive(backup.getInstanceId(), id);
                    paths.createDirectory(paths.deleted(task.getId()).getParent());
                    if (Files.exists(archive, LinkOption.NOFOLLOW_LINKS)) FileUtils.moveDirectory(archive, paths.deleted(task.getId()));
                    transactions.executeWithoutResult(status -> {
                        requireOne(backups.deleteById(id));
                        finish(task, "running", "committed", null);
                    });
                    cleanup(task);
                    finish(task, "succeeded", "committed", null);
                } catch (IOException | RuntimeException exception) {
                    recoverTask(task, exception);
                    throw exception;
                }
            }
        }
    }

    /**
     * 生成持久化任务记录
     *
     * @param instance 实例
     * @param backupId 备份 ID
     * @param type     任务类型
     */
    private BackupTaskEntity newTask(InstanceEntity instance, Long backupId, String type) {
        return BackupTaskEntity.builder().id(IdWorker.getId()).instanceId(instance.getId()).backupId(backupId)
                .coreId(instance.getCoreId()).javaId(instance.getJavaId()).type(type)
                .status("queued").phase("preparing").processedBytes(0L).totalBytes(0L).build();
    }

    /**
     * 接入有界任务队列, 拒绝时释放持久化占用
     *
     * @param task   任务
     * @param action 执行逻辑
     */
    private void submit(BackupTaskEntity task, TaskAction action) {
        try {
            executor.execute(() -> {
                try { action.run(); }
                catch (Exception exception) {
                    if (Thread.currentThread().isInterrupted()) {
                        log.warn("备份任务因关闭中断, 保留任务供重启处理, 任务 ID: {}", task.getId());
                        return;
                    }
                    recoverTask(task, exception);
                }
            });
        } catch (RejectedExecutionException exception) {
            finish(task, "failed", "preparing", "备份任务队列已满或正在关闭");
            throw new BusinessException(ResultCode.CONFLICT, "备份任务队列已满或正在关闭");
        }
    }

    /**
     * 执行完整备份并发布可用记录
     *
     * @param task   任务
     * @param remark 备注
     */
    private void backup(BackupTaskEntity task, String remark) throws IOException {
        InstanceEntity instance = requireStopped(task.getInstanceId());
        Path directory = paths.instance(instance.getId());
        verifySettings(directory, instance);
        CoreEntity core = cores.requireCore(instance.getCoreId());
        JavaRuntimeEntity runtime = runtimes.selectById(instance.getJavaId());
        if (runtime == null) throw new IOException("备份引用的 Java 不存在");
        phase(task, "scanning");
        var entries = archives.scan(directory);
        long bytes = entries.stream().filter(entry -> !entry.directory()).mapToLong(BackupArchive.Entry::size).sum();
        long files = entries.stream().filter(entry -> !entry.directory()).count();
        task.setTotalBytes(bytes);
        BackupManifest manifest = new BackupManifest(1, task.getBackupId(), buildProperties.getIfAvailable() == null ? null : buildProperties.getObject().getVersion(),
                LocalDateTime.now(), instance, core, runtime, files, bytes);
        verifyResources(manifest);
        verifyInstanceCore(directory, manifest);
        String manifestJson = json.writeValueAsString(manifest);
        Path temporary = paths.temporary(task.getId());
        paths.createDirectory(temporary.getParent());
        requireSpace(temporary.getParent(), bytes, files);
        phase(task, "packing");
        archives.pack(directory, temporary, entries, manifestJson, progress(task));
        phase(task, "verifying");
        archives.read(temporary, null, manifestJson, bytes, files, progress(task));
        String sha256 = digest(temporary);
        Path archive = paths.archive(instance.getId(), task.getBackupId());
        paths.createDirectory(archive.getParent());
        task.setArchiveSha256(sha256);
        phase(task, "publishing");
        FileUtils.moveDirectory(temporary, archive);
        BackupEntity backup = BackupEntity.builder().id(task.getBackupId()).instanceId(instance.getId())
                .instanceName(instance.getName()).createTime(manifest.createdAt()).coreId(instance.getCoreId()).javaId(instance.getJavaId()).remark(remark)
                .filePath(properties.getDataDirectory().relativize(archive).toString()).fileSize(Files.size(archive))
                .originalSize(bytes).fileCount(files).sha256(sha256).manifest(manifestJson).build();
        transactions.executeWithoutResult(status -> {
            requireOne(backups.insert(backup));
            finish(task, "succeeded", "committed", null);
        });
        log.info("实例备份完成, 实例 ID: {}, 备份 ID: {}", instance.getId(), backup.getId());
    }

    /**
     * 解压校验后切换目录, 事务提交设置与完成标记
     *
     * @param task   恢复任务
     * @param backup 备份记录
     */
    private void restoreFiles(BackupTaskEntity task, BackupEntity backup) throws IOException {
        InstanceEntity current = requireStopped(task.getInstanceId());
        BackupManifest manifest = manifest(backup);
        verifyResources(manifest);
        Path archive = paths.archive(current.getId(), backup.getId());
        phase(task, "verifying");
        if (!matches(archive, backup.getSha256())) throw new IOException("备份摘要校验失败");
        Path staging = paths.staging(task.getId());
        paths.createDirectory(staging.getParent());
        requireSpace(staging.getParent(), backup.getOriginalSize(), backup.getFileCount());
        task.setTotalBytes(backup.getOriginalSize());
        phase(task, "extracting");
        archives.read(archive, staging, backup.getManifest(), backup.getOriginalSize(), backup.getFileCount(), progress(task));
        verifySettings(staging, manifest.instance());
        verifyInstanceCore(staging, manifest);
        configs.writeJvmArguments(staging, manifest.instance());
        requireStopped(task.getInstanceId());
        Path original = paths.instance(task.getInstanceId());
        phase(task, "swapping");
        FileUtils.moveDirectory(original, paths.rollback(task.getId()));
        phase(task, "old-moved");
        FileUtils.moveDirectory(staging, original);
        phase(task, "installed");
        InstanceEntity restored = manifest.instance().toBuilder().id(current.getId()).name(current.getName())
                .createTime(current.getCreateTime()).updateTime(LocalDateTime.now()).build();
        transactions.executeWithoutResult(status -> {
            // 显式更新备注, 保留空值恢复的语义
            requireOne(instances.update(restored, Wrappers.<InstanceEntity>lambdaUpdate()
                    .eq(InstanceEntity::getId, current.getId()).set(InstanceEntity::getRemark, restored.getRemark())));
            finish(task, "running", "committed", null);
        });
        resetInstance(task.getInstanceId());
        cleanup(task);
        finish(task, "succeeded", "committed", null);
        log.info("实例备份恢复完成, 实例 ID: {}, 备份 ID: {}", current.getId(), backup.getId());
    }

    /**
     * 检查服务端文件中的受管字段与快照一致
     *
     * @param directory 实例目录
     * @param instance  实例设置
     */
    private void verifySettings(Path directory, InstanceEntity instance) throws IOException {
        var actual = configs.readProperties(directory);
        for (var entry : InstanceSettings.toProperties(instance).entrySet()) {
            if (!entry.getValue().equals(actual.get(entry.getKey()))) throw new IOException("服务端配置与实例设置不一致, 请先保存同步: " + entry.getKey());
        }
    }

    /**
     * 核对归档中的实例核心与资源快照一致
     *
     * @param directory 实例目录
     * @param manifest  备份快照
     */
    private void verifyInstanceCore(Path directory, BackupManifest manifest) throws IOException {
        Path core = paths.check(directory.resolve(manifest.core().getFileName()));
        if (!Files.isRegularFile(core, LinkOption.NOFOLLOW_LINKS) || !matches(core, manifest.core().getSha256())) throw new IOException("实例核心文件与资源记录不一致");
    }

    /**
     * 验证资源身份及已登记文件, 不推测游戏版本兼容性
     *
     * @param manifest 备份清单
     */
    private void verifyResources(BackupManifest manifest) throws IOException {
        if (manifest.formatVersion() != 1 || manifest.instance() == null || manifest.core() == null || manifest.runtime() == null) throw new IOException("备份格式不受支持");
        CoreEntity core = cores.requireCore(manifest.instance().getCoreId());
        JavaRuntimeEntity runtime = runtimes.selectById(manifest.instance().getJavaId());
        CoreEntity expected = manifest.core();
        if (!Objects.equals(core.getId(), expected.getId()) || !Objects.equals(core.getCoreType(), expected.getCoreType())
                || !Objects.equals(core.getVersion(), expected.getVersion()) || !Objects.equals(core.getBuildNumber(), expected.getBuildNumber())
                || !Objects.equals(core.getFileName(), expected.getFileName()) || !Objects.equals(core.getSha256(), expected.getSha256())
                || !matches(cores.getFile(core), expected.getSha256())) throw new IOException("备份核心身份或文件不匹配");
        JavaRuntimeEntity java = manifest.runtime();
        if (runtime == null || !Objects.equals(runtime.getId(), java.getId()) || !Objects.equals(runtime.getJavaPath(), java.getJavaPath())
                || !Objects.equals(runtime.getVersion(), java.getVersion()) || !Objects.equals(runtime.getVendor(), java.getVendor())
                || !Objects.equals(runtime.getMajorVersion(), java.getMajorVersion()) || !Objects.equals(runtime.getOs(), java.getOs())
                || !Objects.equals(runtime.getArchitecture(), java.getArchitecture()) || !Objects.equals(runtime.getImageType(), java.getImageType())
                || !Objects.equals(runtime.getJvmImpl(), java.getJvmImpl())) throw new IOException("备份 Java 资源身份不匹配");
        installer.resolveDirectory(properties.getDataDirectory(), runtime.getJavaPath(), runtime.getMajorVersion());
        InstanceSettings.validate(manifest.instance());
    }

    /**
     * 解析并核对持久化的备份清单
     *
     * @param backup 备份记录
     */
    private BackupManifest manifest(BackupEntity backup) throws IOException {
        BackupManifest manifest = json.readValue(backup.getManifest(), BackupManifest.class);
        if (!Objects.equals(manifest.backupId(), backup.getId()) || manifest.instance() == null
                || !Objects.equals(manifest.instance().getId(), backup.getInstanceId())
                || manifest.fileCount() != backup.getFileCount() || manifest.originalSize() != backup.getOriginalSize()) throw new IOException("备份清单与记录不匹配");
        return manifest;
    }

    /**
     * 确认进程已停止, 保留无法确认的运行保护
     *
     * @param id 实例 ID
     */
    private InstanceEntity requireStopped(Long id) throws IOException {
        InstanceEntity instance = instances.selectById(id);
        if (instance == null) throw new BusinessException(ResultCode.NOT_FOUND, "实例不存在");
        InstanceState state = states.getState(id);
        if ((state != InstanceState.STOPPED && state != InstanceState.ERROR) || sessions.isRunning(id)) throw new BusinessException(ResultCode.CONFLICT, "请先停止实例");
        protection.requireInactive(id);
        Path directory = paths.instance(id);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("实例目录不存在");
        return instance;
    }

    /**
     * 分块计算摘要, 关闭时保留中断状态并停止读取
     *
     * @param file 文件路径
     */
    private String digest(Path file) throws IOException {
        paths.check(file);
        var digest = HashUtils.newSha256();
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[65536];
            int length;
            while ((length = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("备份摘要计算被中断");
                digest.update(buffer, 0, length);
            }
        }
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    /**
     * 比较记录中的摘要
     *
     * @param file     文件路径
     * @param expected 预期摘要
     */
    private boolean matches(Path file, String expected) throws IOException {
        return expected != null && expected.equalsIgnoreCase(digest(file));
    }

    /**
     * 检查工作磁盘剩余空间, 额外预留归档条目开销
     *
     * @param directory 工作目录
     * @param bytes     原始大小
     * @param count     文件数
     */
    private void requireSpace(Path directory, long bytes, long count) throws IOException {
        long overhead = Math.max(16L * 1024 * 1024, bytes / 100 + count * 512);
        if (bytes < 0 || count < 0 || bytes > Long.MAX_VALUE - overhead || Files.getFileStore(directory).getUsableSpace() < bytes + overhead) throw new IOException("备份或恢复工作磁盘空间不足");
    }

    /**
     * 按时间节流保存字节进度
     *
     * @param task 任务
     */
    private LongConsumer progress(BackupTaskEntity task) {
        long[] last = {0};
        return bytes -> {
            task.setProcessedBytes(bytes);
            long now = System.nanoTime();
            if (now - last[0] >= TimeUnit.MILLISECONDS.toNanos(500)) {
                persist(task);
                last[0] = now;
            }
        };
    }

    /**
     * 在文件操作前持久化任务阶段
     *
     * @param task  任务
     * @param phase 阶段
     */
    private void phase(BackupTaskEntity task, String phase) {
        task.setStatus("running");
        task.setPhase(phase);
        task.setProcessedBytes(0L);
        persist(task);
    }

    /**
     * 完成任务或登记中断处理结果
     *
     * @param task   任务
     * @param status 状态
     * @param phase  阶段
     * @param error  错误摘要
     */
    private void finish(BackupTaskEntity task, String status, String phase, String error) {
        task.setStatus(status);
        task.setPhase(phase);
        task.setError(error);
        if ("running".equals(status) && "committed".equals(phase)) task.setCleanupNotice("目录变更已提交, 等待清理临时目录");
        persist(task);
    }

    /**
     * 保存完整任务状态, 显式清空错误和清理提示
     *
     * @param task 任务
     */
    private void persist(BackupTaskEntity task) {
        requireOne(tasks.update(task, Wrappers.<BackupTaskEntity>lambdaUpdate().eq(BackupTaskEntity::getId, task.getId())
                .set(BackupTaskEntity::getError, task.getError()).set(BackupTaskEntity::getCleanupNotice, task.getCleanupNotice())));
    }

    /**
     * 要求持久化操作确实生效
     *
     * @param count 受影响行数
     */
    private void requireOne(int count) {
        if (count != 1) throw new BusinessException(ResultCode.CONFLICT, "备份记录已发生变化");
    }

    /**
     * 获取已完成备份
     *
     * @param id 备份 ID
     */
    private BackupEntity requireBackup(Long id) {
        BackupEntity backup = backups.selectById(id);
        if (backup == null) throw new BusinessException(ResultCode.NOT_FOUND, "备份不存在");
        return backup;
    }

    /**
     * 完成目录恢复后的内存状态刷新
     *
     * @param id 实例 ID
     */
    private void resetInstance(Long id) {
        follower.stop(id);
        logs.remove(id);
        states.remove(id);
        states.initialize(id);
    }

    /**
     * 清理当前任务拥有的临时内容, 保留清理失败提示
     *
     * @param task 任务
     */
    private void cleanup(BackupTaskEntity task) {
        try {
            FileUtils.deleteDirectory(paths.staging(task.getId()));
            FileUtils.deleteDirectory(paths.rollback(task.getId()));
            Files.deleteIfExists(paths.temporary(task.getId()));
            Files.deleteIfExists(paths.deleted(task.getId()));
            task.setCleanupNotice(null);
        } catch (IOException | RuntimeException exception) {
            task.setCleanupNotice("任务已完成, 临时文件待清理, 任务 ID: " + task.getId());
            log.warn("备份任务临时文件清理失败, 任务 ID: {}", task.getId(), exception);
        }
        persist(task);
    }

    /**
     * 根据数据库提交结果和实际目录恢复中断任务
     *
     * @param task    任务
     * @param failure 原始失败
     */
    private void recoverTask(BackupTaskEntity task, Exception failure) {
        log.warn("备份任务执行未完成, 任务 ID: {}", task.getId(), failure);
        try {
            BackupTaskEntity persisted = task(task.getId());
            if ("committed".equals(persisted.getPhase())) {
                if ("restore".equals(persisted.getType())) resetInstance(persisted.getInstanceId());
                cleanup(persisted);
                finish(persisted, "succeeded", "committed", null);
                return;
            }
            task = persisted;
            task.setStatus("recovering");
            persist(task);
            if ("restore".equals(task.getType())) rollback(task);
            else if ("backup".equals(task.getType())) {
                if (backups.selectById(task.getBackupId()) != null) throw new IOException("备份发布状态不明确");
                Path published = paths.archive(task.getInstanceId(), task.getBackupId());
                if (Files.exists(published, LinkOption.NOFOLLOW_LINKS)) {
                    if (!"publishing".equals(task.getPhase()) || !matches(published, task.getArchiveSha256())) throw new IOException("无法确认归档归属");
                    Files.delete(published);
                }
            } else if ("delete".equals(task.getType())) {
                Path temporary = paths.deleted(task.getId());
                if (backups.selectById(task.getBackupId()) == null) throw new IOException("备份删除状态不明确");
                if (Files.exists(temporary, LinkOption.NOFOLLOW_LINKS)) FileUtils.moveDirectory(temporary, paths.archive(task.getInstanceId(), task.getBackupId()));
            }
            String reason = failure instanceof java.nio.file.FileSystemException ? "文件访问或磁盘操作失败" : failure.getMessage();
            if (reason == null) reason = failure.getClass().getSimpleName();
            cleanup(task);
            if (failure instanceof org.springframework.dao.DataAccessException) reason = "数据库操作失败";
            finish(task, "failed", "rolled-back", "任务失败且原始数据已保留, 原因: " + reason.substring(0, Math.min(500, reason.length())));
        } catch (Exception recoveryFailure) {
            log.error("备份任务自动恢复失败, 任务 ID: {}", task.getId(), recoveryFailure);
            try { finish(task, "blocked", task.getPhase(), "任务无法自动恢复, 请检查任务目录, 任务 ID: " + task.getId()); }
            catch (RuntimeException persistenceFailure) { log.error("备份任务保护状态保存失败, 任务 ID: {}", task.getId(), persistenceFailure); }
        }
    }

    /**
     * 在确认无进程时将原目录放回实例路径
     *
     * @param task 恢复任务
     */
    private void rollback(BackupTaskEntity task) throws IOException {
        if (sessions.isRunning(task.getInstanceId())) throw new IOException("实例进程仍存在");
        Path original = paths.instance(task.getInstanceId());
        Path old = paths.rollback(task.getId());
        Path staging = paths.staging(task.getId());
        if (Files.exists(old, LinkOption.NOFOLLOW_LINKS)) {
            task.setPhase("rolling-back");
            persist(task);
            // 原目录中保留旧运行记录, 回滚前仍需检查进程身份
            if (Files.exists(old.resolve(".minehub/active"), LinkOption.NOFOLLOW_LINKS)) throw new IOException("原目录仍包含运行标记");
            if (Files.exists(original.resolve(".minehub/active"), LinkOption.NOFOLLOW_LINKS)) throw new IOException("新目录包含运行标记");
            if (Files.exists(original, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.exists(staging, LinkOption.NOFOLLOW_LINKS)) throw new IOException("恢复目录状态不明确");
                FileUtils.moveDirectory(original, staging);
            }
            FileUtils.moveDirectory(old, original);
        } else {
            protection.requireInactive(task.getInstanceId());
            if (!Files.isDirectory(original, LinkOption.NOFOLLOW_LINKS)
                    || "old-moved".equals(task.getPhase()) || "installed".equals(task.getPhase())) throw new IOException("无法找到恢复前实例目录");
        }
    }

    /**
     * 在普通实例进程恢复之前处理所有未完成任务
     *
     * @param args 启动参数
     */
    @Override
    public void run(ApplicationArguments args) {
        for (BackupTaskEntity task : tasks.selectList(Wrappers.<BackupTaskEntity>lambdaQuery()
                .in(BackupTaskEntity::getStatus, BackupGuard.ACTIVE))) {
            if ("blocked".equals(task.getStatus())) continue;
            recoverTask(task, new IOException("后端重启, 检查未完成任务"));
        }
        for (BackupTaskEntity task : tasks.selectList(Wrappers.<BackupTaskEntity>lambdaQuery()
                .notIn(BackupTaskEntity::getStatus, BackupGuard.ACTIVE).isNotNull(BackupTaskEntity::getCleanupNotice))) {
            if ("restore".equals(task.getType()) && "succeeded".equals(task.getStatus())) resetInstance(task.getInstanceId());
            cleanup(task);
        }
        guard.ready();
    }

    /** 应用关闭时等待任务完成, 超时中断并保留持久化记录 */
    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /** 定义允许报告文件错误的异步任务 */
    @FunctionalInterface
    private interface TaskAction { void run() throws IOException; }
}
