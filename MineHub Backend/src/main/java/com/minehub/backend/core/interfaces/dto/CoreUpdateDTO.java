package com.minehub.backend.core.interfaces.dto;

import com.minehub.backend.core.infrastructure.constants.CoreConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定义核心信息更新请求
 *
 * @param fileName 核心文件名
 * @param remark   核心备注, 可为空
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record CoreUpdateDTO(
        @NotBlank
        @Size(max = CoreConstants.FILE_NAME_MAX_LENGTH)
        String fileName,

        @Size(max = CoreConstants.REMARK_MAX_LENGTH)
        String remark
) {}
