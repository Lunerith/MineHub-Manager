package com.minehub.backend.common.infrastructure.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 外部 HTTP 请求配置
 *
 * @param connectTimeout 连接超时
 * @param readTimeout    读取超时
 * @param userAgent      请求客户端标识
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@ConfigurationProperties(prefix = "minehub.http-client")
public record HttpClientProperties(Duration connectTimeout, Duration readTimeout, String userAgent) {}
