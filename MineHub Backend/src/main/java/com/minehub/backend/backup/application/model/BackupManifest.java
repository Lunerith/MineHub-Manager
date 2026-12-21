package com.minehub.backend.backup.application.model;

import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;

/**
 * 保存归档格式与实例资源快照
 *
 * @param formatVersion 归档格式版本
 * @param backupId      备份 ID
 * @param minehubVersion MineHub 版本
 * @param createdAt      备份快照时间
 * @param instance      实例设置快照
 * @param core          核心身份
 * @param runtime       Java 身份
 * @param fileCount     文件数量
 * @param originalSize  原始字节数
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record BackupManifest(int formatVersion, Long backupId, String minehubVersion, java.time.LocalDateTime createdAt,
                             InstanceEntity instance, CoreEntity core,
                             JavaRuntimeEntity runtime, long fileCount, long originalSize) {}
