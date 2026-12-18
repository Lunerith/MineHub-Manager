package com.minehub.backend.java.interfaces.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.minehub.backend.java.infrastructure.constants.JavaRuntimeConstants;
import jakarta.validation.constraints.Size;

/**
 * 定义 Java 运行环境备注更新请求
 *
 * @param remark 运行环境备注, 显式传入 null 或空白字符串时清空
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record JavaUpdateDTO(

        @JsonProperty(required = true)
        @Size(max = JavaRuntimeConstants.REMARK_MAX_LENGTH)
        String remark
) {}
