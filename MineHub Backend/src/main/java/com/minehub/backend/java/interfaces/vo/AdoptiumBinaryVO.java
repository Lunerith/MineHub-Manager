package com.minehub.backend.java.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 定义 Adoptium 二进制构建信息
 *
 * @param os           操作系统
 * @param architecture CPU 架构
 * @param imageType    运行环境类型
 * @param jvmImpl      JVM 实现
 * @param packageInfo  下载包信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdoptiumBinaryVO(
        String os,
        String architecture,
        @JsonProperty("image_type") String imageType,
        @JsonProperty("jvm_impl") String jvmImpl,
        @JsonProperty("package") AdoptiumPackageVO packageInfo
) {}