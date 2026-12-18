package com.minehub.backend.instance.interfaces.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

/**
 * 定义服务端配置合并更新请求
 *
 * @param properties 需要修改的配置键值, 空字符串表示删除该键
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record PropertiesUpdateDTO(
        @NotNull
        @NotEmpty
        Map<String, String> properties
) {}
