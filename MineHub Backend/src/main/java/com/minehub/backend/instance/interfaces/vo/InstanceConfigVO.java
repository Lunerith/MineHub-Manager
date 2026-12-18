package com.minehub.backend.instance.interfaces.vo;

import java.util.Map;

/**
 * 定义实例配置响应数据
 *
 * @param eula       是否同意 EULA
 * @param properties server.properties 中的配置键值
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record InstanceConfigVO(boolean eula, Map<String, String> properties) {}
