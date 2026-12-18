package com.minehub.backend.common.infrastructure.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 跨域请求配置
 *
 * @param allowedOrigin 允许的前端来源
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@ConfigurationProperties(prefix = "minehub.cors")
public record CorsProperties(String allowedOrigin) {}
