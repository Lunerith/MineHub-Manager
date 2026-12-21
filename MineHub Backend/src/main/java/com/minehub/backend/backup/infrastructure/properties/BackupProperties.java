package com.minehub.backend.backup.infrastructure.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.Min;

/**
 * 配置实例归档的资源上限
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "minehub.backup")
public class BackupProperties {

    // 单次归档的最大未压缩字节数
    @Min(1)
    private long maxBytes = 1099511627776L;

    // 单次归档的最大条目数
    @Min(1)
    private int maxEntries = 1000000;
}
