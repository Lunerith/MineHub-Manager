package com.minehub.backend.instance.interfaces.dto;

import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定义实例命令请求
 *
 * @param command 发送到服务端的命令
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record InstanceCommandDTO(

        @NotBlank
        @Size(max = InstanceConstants.COMMAND_MAX_LENGTH)
        String command
) {}
