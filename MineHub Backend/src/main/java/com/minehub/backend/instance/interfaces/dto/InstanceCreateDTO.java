package com.minehub.backend.instance.interfaces.dto;

import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 定义实例创建请求
 *
 * @param name   实例名称
 * @param coreId 使用的核心 ID
 * @param javaId 使用的 Java 运行环境 ID
 * @param port   服务端口
 * @param remark 实例备注
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record InstanceCreateDTO(

        @NotBlank
        @Size(max = InstanceConstants.NAME_MAX_LENGTH)
        String name,

        @NotNull
        Long coreId,

        @NotNull
        Long javaId,

        @NotNull
        @Min(InstanceConstants.MIN_PORT)
        @Max(InstanceConstants.MAX_PORT)
        Integer port,

        @Size(max = InstanceConstants.REMARK_MAX_LENGTH)
        String remark
) {}
