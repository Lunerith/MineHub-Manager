package com.minehub.backend.common.infrastructure.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/**
 * 定义 MineHub 项目配置
 *
 * @param dataDirectory 运行数据根目录
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@ConfigurationProperties(prefix = "minehub")
public record MineHubProperties(Path dataDirectory) {

    /**
     * 获取规范化的运行数据根目录
     *
     * @return 运行数据根目录
     */
    public Path getDataDirectory() { return dataDirectory.toAbsolutePath().normalize(); }
}