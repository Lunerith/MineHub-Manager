package com.minehub.backend.backup.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.minehub.backend.common.infrastructure.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/**
 * 保存备份与恢复任务的进度和中断恢复阶段
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@NoArgsConstructor
@SuperBuilder(toBuilder = true)
@TableName("MC_BACKUP_TASKS")
public class BackupTaskEntity extends BaseEntity {

    // 实例 ID
    private Long instanceId;

    // 备份 ID
    private Long backupId;

    // 任务核心引用
    private Long coreId;

    // 任务 Java 引用
    private Long javaId;

    // 任务类型
    private String type;

    // 任务状态
    private String status;

    // 执行阶段
    private String phase;

    // 已处理字节数
    private Long processedBytes;

    // 总字节数
    private Long totalBytes;

    // 发布归档前持久化的所有权校验摘要
    private String archiveSha256;

    // 错误摘要
    private String error;

    // 清理提示
    private String cleanupNotice;
}
