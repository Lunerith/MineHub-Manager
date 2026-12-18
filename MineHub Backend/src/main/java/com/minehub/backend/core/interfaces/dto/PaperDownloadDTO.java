package com.minehub.backend.core.interfaces.dto;

import com.minehub.backend.core.infrastructure.constants.CoreConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定义 Paper 核心下载请求参数
 *
 * @param version Paper 版本
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record PaperDownloadDTO(

        @NotBlank
        @Size(max = CoreConstants.VERSION_MAX_LENGTH)
        String version
) {}
