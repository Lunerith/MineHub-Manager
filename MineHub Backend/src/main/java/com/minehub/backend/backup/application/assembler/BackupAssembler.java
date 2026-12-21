package com.minehub.backend.backup.application.assembler;

import com.minehub.backend.backup.infrastructure.persistence.entity.BackupEntity;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupTaskEntity;
import com.minehub.backend.backup.interfaces.vo.BackupVO;
import com.minehub.backend.backup.interfaces.vo.BackupTaskVO;
import lombok.experimental.UtilityClass;

/**
 * 转换备份与任务响应, 隐藏内部路径与设置快照
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class BackupAssembler {

    /**
     * 转换备份信息
     *
     * @param entity 备份记录
     */
    public BackupVO toVO(BackupEntity entity) {
        return new BackupVO(entity.getId(), entity.getInstanceId(), entity.getInstanceName(), entity.getRemark(), entity.getFileSize(), entity.getOriginalSize(), entity.getFileCount(), entity.getCreateTime());
    }

    /**
     * 转换任务信息
     *
     * @param entity 任务记录
     */
    public BackupTaskVO toVO(BackupTaskEntity entity) {
        return new BackupTaskVO(entity.getId(), entity.getInstanceId(), entity.getBackupId(), entity.getType(), entity.getStatus(), entity.getPhase(), entity.getProcessedBytes(), entity.getTotalBytes(), entity.getError(), entity.getCleanupNotice());
    }
}
