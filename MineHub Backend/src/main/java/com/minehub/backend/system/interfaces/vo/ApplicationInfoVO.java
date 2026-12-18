package com.minehub.backend.system.interfaces.vo;

/**
 * 定义 MineHub 运行信息
 *
 * @param applicationVersion 应用版本
 * @param dataDirectory      数据根目录
 * @param javaVersion        后端 Java 版本
 * @param javaVendor         后端 Java 发行方
 * @param javaHome           后端 Java 目录
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record ApplicationInfoVO(
        String applicationVersion,
        String dataDirectory,
        String javaVersion,
        String javaVendor,
        String javaHome
) {}