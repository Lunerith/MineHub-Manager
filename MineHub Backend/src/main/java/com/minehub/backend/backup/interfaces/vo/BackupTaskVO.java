package com.minehub.backend.backup.interfaces.vo;

/**
 * 返回任务执行状态
 *
 * @param id             任务 ID
 * @param instanceId     实例 ID
 * @param backupId       备份 ID
 * @param type           类型
 * @param status         状态
 * @param phase          执行阶段
 * @param processedBytes 已处理字节数
 * @param totalBytes     总字节数
 * @param error          错误摘要
 * @param cleanupNotice  清理提示
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record BackupTaskVO(
        Long id,
        Long instanceId,
        Long backupId,
        String type,
        String status,
        String phase,
        Long processedBytes,
        Long totalBytes,
        String error,
        String cleanupNotice
) {}
