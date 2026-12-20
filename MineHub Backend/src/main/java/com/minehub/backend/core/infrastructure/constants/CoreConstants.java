package com.minehub.backend.core.infrastructure.constants;

import lombok.experimental.UtilityClass;

/**
 * 核心文件和版本约束
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class CoreConstants {

    public static final String PAPER = "PAPER";            // Paper 核心入库时使用的类型编码
    public static final String FORGE = "FORGE";            // Forge 核心类型编码
    public static final String DIRECTORY = "cores";        // 数据目录下存放核心文件的子目录
    public static final String JAR_EXTENSION = ".jar";     // 核心文件名必须包含的扩展名
    public static final int VERSION_MAX_LENGTH = 64;       // Paper 版本号的最大长度
    public static final int FILE_NAME_MAX_LENGTH = 255;    // 核心文件名的最大长度, 包含扩展名
    public static final int REMARK_MAX_LENGTH = 500;       // 核心备注的最大长度
}
