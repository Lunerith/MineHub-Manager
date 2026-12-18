package com.minehub.backend.java.interfaces.dto;

import com.minehub.backend.java.infrastructure.constants.JavaRuntimeConstants;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 定义 Java 运行环境下载请求
 *
 * @param majorVersion Java 大版本
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record JavaDownloadDTO(

        @NotNull
        @Min(JavaRuntimeConstants.MIN_MAJOR_VERSION)
        @Max(JavaRuntimeConstants.MAX_MAJOR_VERSION)
        Integer majorVersion
) {}
