package com.minehub.backend.instance.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.minehub.backend.common.infrastructure.entity.BaseEntity;
import lombok.Builder;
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

    // 游戏模式
    @Builder.Default
    private String gameMode = "survival";

    // 游戏难度
    @Builder.Default
    private String difficulty = "easy";

    // 白名单模式
    @Builder.Default
    private Boolean whiteList = false;

    // 在线模式
    @Builder.Default
    private Boolean onlineMode = true;

    // 初始内存, 单位 MiB
    @Builder.Default
    private Integer initialMemory = 512;

    // 最大内存, 单位 MiB
    @Builder.Default
    private Integer maxMemory = 1024;

    // 最大在线玩家数量
    @Builder.Default
    private Integer maxPlayers = 20;

    // 实例备注
    private String remark;
}
