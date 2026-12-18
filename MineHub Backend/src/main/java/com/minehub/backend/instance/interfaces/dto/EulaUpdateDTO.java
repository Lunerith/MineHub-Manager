package com.minehub.backend.instance.interfaces.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 定义 EULA 状态更新请求
 *
 * @param eula 是否同意 EULA
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record EulaUpdateDTO(
        @NotNull
        Boolean eula
) {}
