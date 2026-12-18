package com.minehub.backend.core.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.minehub.backend.common.infrastructure.entity.BaseEntity;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * 核心持久化实体
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@NoArgsConstructor
@TableName("MC_CORES")
@SuperBuilder(toBuilder = true)
public class CoreEntity extends BaseEntity {

    // 核心类型
    private String coreType;

    // Minecraft 版本
    private String version;

    // 构建编号
    private Integer buildNumber;

    // 本地文件名
    private String fileName;

    // 文件大小
    private Long fileSize;

    // 相对于数据根目录的文件路径
    private String filePath;

    // 文件 SHA-256
    private String sha256;

    // 核心备注
    private String remark;
}
