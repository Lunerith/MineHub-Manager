package com.minehub.backend.backup.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.minehub.backend.common.infrastructure.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/**
 * 保存已完成备份的信息与设置快照
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@NoArgsConstructor
@SuperBuilder(toBuilder = true)
@TableName("MC_BACKUPS")
public class BackupEntity extends BaseEntity {

    // 原实例 ID
    private Long instanceId;

    // 原实例名称
    private String instanceName;

    // 核心引用
    private Long coreId;

    // Java 引用
    private Long javaId;

    // 备份备注
    private String remark;

    // 备份相对路径
    private String filePath;

    // 压缩大小
    private Long fileSize;

    // 原始大小
    private Long originalSize;

    // 文件数量
    private Long fileCount;

    // 备份摘要
    private String sha256;

    // 备份清单
    private String manifest;
}
