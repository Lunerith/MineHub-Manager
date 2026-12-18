package com.minehub.backend.java.infrastructure.constants;

import lombok.experimental.UtilityClass;

/**
 * Java 运行环境安装目录和字段约束
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class JavaRuntimeConstants {

    public static final String DIRECTORY = "runtimes";      // 数据目录下的运行环境根目录
    public static final String INSTALL_PREFIX = "temurin-"; // MineHub 安装的 Temurin 目录前缀
    public static final int MIN_MAJOR_VERSION = 8;          // 允许请求下载的最小 Java 主版本号
    public static final int MAX_MAJOR_VERSION = 99;         // 允许请求下载的最大 Java 主版本号
    public static final int REMARK_MAX_LENGTH = 500;        // 运行环境备注的最大长度
}
