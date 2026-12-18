package com.minehub.backend.java.interfaces.vo;

import lombok.Builder;

import java.time.LocalDateTime;

/**
 * 定义 Java 运行环境响应数据
 *
 * @param id           运行环境 ID
 * @param vendor       Java 发行版
 * @param majorVersion Java 大版本
 * @param version      Java 完整版本
 * @param os           操作系统
 * @param architecture 系统架构
 * @param imageType    运行环境类型
 * @param jvmImpl      JVM 实现
 * @param javaPath     相对于数据根目录的 Java 可执行文件路径
 * @param remark       运行环境备注
 * @param createTime   创建时间
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Builder
public record JavaRuntimeVO(
        Long id,
        String vendor,
        Integer majorVersion,
        String version,
        String os,
        String architecture,
        String imageType,
        String jvmImpl,
        String javaPath,
        String remark,
        LocalDateTime createTime
) {}