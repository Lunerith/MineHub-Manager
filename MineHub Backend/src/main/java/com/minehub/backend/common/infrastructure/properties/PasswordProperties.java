package com.minehub.backend.common.infrastructure.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 定义密码哈希配置
 *
 * @param algorithm     哈希算法
 * @param format        哈希格式标识
 * @param iterations    迭代次数
 * @param saltLength    盐长度
 * @param keyLength     密钥长度
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@ConfigurationProperties(prefix = "minehub.security.password")
public record PasswordProperties(
        String algorithm,
        String format,
        int iterations,
        int saltLength,
        int keyLength
) {}