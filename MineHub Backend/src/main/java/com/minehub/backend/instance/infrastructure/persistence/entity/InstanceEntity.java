package com.minehub.backend.instance.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.minehub.backend.common.infrastructure.entity.BaseEntity;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * 服务器实例持久化实体
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@NoArgsConstructor
@TableName("MC_INSTANCES")
@SuperBuilder(toBuilder = true)
public class InstanceEntity extends BaseEntity {

    // 实例名称
    private String name;

    // 使用的核心 ID
    private Long coreId;

    // 使用的 Java 运行环境 ID
    private Long javaId;

    // 服务端口
    private Integer port;

    // 实例备注
    private String remark;
}
