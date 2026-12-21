package com.minehub.backend.backup.application.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupEntity;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupTaskEntity;
import com.minehub.backend.backup.infrastructure.persistence.mapper.BackupMapper;
import com.minehub.backend.backup.infrastructure.persistence.mapper.BackupTaskMapper;
import com.minehub.backend.common.application.port.MaintenanceGuard;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 通过持久化任务保护实例文件及备份依赖资源
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class BackupGuard implements MaintenanceGuard {

    public static final Set<String> ACTIVE = Set.of("queued", "running", "recovering", "blocked");
    private final BackupMapper backups;
    private final BackupTaskMapper tasks;
    private final java.util.Map<Long, java.util.concurrent.atomic.AtomicInteger> downloads = new ConcurrentHashMap<>();
    private volatile boolean ready;

    /** 标记中断任务检查已完成 */
    public void ready() { ready = true; }

    /**
     * 拒绝尚在恢复检查中或存在活动任务的实例操作
     *
     * @param id 实例 ID
     */
    @Override
    public void requireInstanceAvailable(Long id) {
        if (!ready) throw new BusinessException(ResultCode.CONFLICT, "备份任务恢复检查尚未完成");
        BackupTaskEntity task = tasks.selectOne(Wrappers.<BackupTaskEntity>lambdaQuery()
                .eq(BackupTaskEntity::getInstanceId, id).in(BackupTaskEntity::getStatus, ACTIVE));
        if (task != null) throw new BusinessException(ResultCode.CONFLICT, "实例正在执行维护任务, 任务 ID: " + task.getId());
    }

    /**
     * 检查已完成备份及任务对核心的引用
     *
     * @param id 核心 ID
     */
    @Override
    public void requireCoreUnused(Long id) {
        if (backups.exists(Wrappers.<BackupEntity>lambdaQuery().eq(BackupEntity::getCoreId, id))
                || tasks.exists(Wrappers.<BackupTaskEntity>lambdaQuery().eq(BackupTaskEntity::getCoreId, id)
                .in(BackupTaskEntity::getStatus, ACTIVE))) {
            throw new BusinessException(ResultCode.CONFLICT, "核心被备份或维护任务引用");
        }
    }

    /**
     * 检查已完成备份及任务对 Java 的引用
     *
     * @param id Java ID
     */
    @Override
    public void requireRuntimeUnused(Long id) {
        if (backups.exists(Wrappers.<BackupEntity>lambdaQuery().eq(BackupEntity::getJavaId, id))
                || tasks.exists(Wrappers.<BackupTaskEntity>lambdaQuery().eq(BackupTaskEntity::getJavaId, id)
                .in(BackupTaskEntity::getStatus, ACTIVE))) {
            throw new BusinessException(ResultCode.CONFLICT, "Java 运行环境被备份或维护任务引用");
        }
    }

    /**
     * 检查归档是否正被读取或恢复
     *
     * @param id 备份 ID
     */
    public void requireBackupUnused(Long id) {
        if (downloads.containsKey(id) || tasks.exists(Wrappers.<BackupTaskEntity>lambdaQuery()
                .eq(BackupTaskEntity::getBackupId, id).in(BackupTaskEntity::getStatus, ACTIVE))) {
            throw new BusinessException(ResultCode.CONFLICT, "备份正在使用中");
        }
    }

    /**
     * 检查恢复任务占用, 允许同时下载同一归档
     *
     * @param id 备份 ID
     */
    public void requireBackupRestorable(Long id) {
        if (tasks.exists(Wrappers.<BackupTaskEntity>lambdaQuery().eq(BackupTaskEntity::getBackupId, id)
                .in(BackupTaskEntity::getStatus, ACTIVE))) throw new BusinessException(ResultCode.CONFLICT, "备份正在被其他任务使用");
    }

    /**
     * 登记下载, 调用方在读取结束后释放
     *
     * @param id 备份 ID
     */
    public void acquireDownload(Long id) {
        downloads.computeIfAbsent(id, key -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
    }

    /**
     * 释放下载占用
     *
     * @param id 备份 ID
     */
    public void releaseDownload(Long id) { downloads.computeIfPresent(id, (key, count) -> count.decrementAndGet() == 0 ? null : count); }
}
