package com.minehub.backend.backup.interfaces.vo;

import java.time.LocalDateTime;

/**
 * 返回备份列表信息
 *
 * @param id             备份 ID
 * @param instanceId     原实例 ID
 * @param instanceName   原实例名称
 * @param remark         备注
 * @param fileSize       压缩大小
 * @param originalSize   原始大小
 * @param fileCount      文件数
 * @param createTime     创建时间
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record BackupVO(
        Long id,
        Long instanceId,
        String instanceName,
        String remark,
        Long fileSize,
        Long originalSize,
        Long fileCount,
        LocalDateTime createTime
) {}
