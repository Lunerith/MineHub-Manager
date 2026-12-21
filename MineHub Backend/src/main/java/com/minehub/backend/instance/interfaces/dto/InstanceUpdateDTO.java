package com.minehub.backend.instance.interfaces.dto;

import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

/**
 * 定义实例更新请求
 *
 * @param name           实例名称
 * @param port           服务端口
 * @param gameMode       游戏模式
 * @param difficulty     游戏难度
 * @param whiteList      白名单模式
 * @param onlineMode     在线模式
 * @param initialMemory  初始内存, 单位 MiB
 * @param maxMemory      最大内存, 单位 MiB
 * @param maxPlayers     最大在线玩家数量
 * @param remark         实例备注
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record InstanceUpdateDTO(

        @NotBlank
        @Size(max = InstanceConstants.NAME_MAX_LENGTH)
        String name,

        @NotNull
        @Min(InstanceConstants.MIN_PORT)
        @Max(InstanceConstants.MAX_PORT)
        Integer port,

        @Pattern(regexp = "survival|creative|adventure|spectator")
        String gameMode,

        @Pattern(regexp = "peaceful|easy|normal|hard")
        String difficulty,

        Boolean whiteList,

        Boolean onlineMode,

        @Min(1)
        Integer initialMemory,

        @Min(1)
        Integer maxMemory,

        @Min(1)
        Integer maxPlayers,

        @Size(max = InstanceConstants.REMARK_MAX_LENGTH)
        String remark
) {}
