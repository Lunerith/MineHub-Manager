package com.minehub.backend.instance.interfaces.vo;

import lombok.Builder;

import java.time.LocalDateTime;

/**
 * 定义实例响应数据
 *
 * @param id             实例 ID
 * @param name           实例名称
 * @param coreId         使用的核心 ID
 * @param javaId         使用的 Java 运行环境 ID
 * @param port           服务端口
 * @param gameMode       游戏模式
 * @param difficulty     游戏难度
 * @param whiteList      白名单模式
 * @param onlineMode     在线模式
 * @param initialMemory  初始内存, 单位 MiB
 * @param maxMemory      最大内存, 单位 MiB
 * @param maxPlayers     最大在线玩家数量
 * @param state          运行状态编码
 * @param remark         实例备注
 * @param createTime     创建时间
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Builder
public record InstanceVO(
        Long id,
        String name,
        Long coreId,
        Long javaId,
        Integer port,
        String gameMode,
        String difficulty,
        Boolean whiteList,
        Boolean onlineMode,
        Integer initialMemory,
        Integer maxMemory,
        Integer maxPlayers,
        String state,
        String remark,
        LocalDateTime createTime
) {}
