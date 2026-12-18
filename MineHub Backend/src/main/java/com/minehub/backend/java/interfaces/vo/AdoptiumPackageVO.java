package com.minehub.backend.java.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 定义 Adoptium 下载包信息
 *
 * @param name     压缩包名称
 * @param link     下载地址
 * @param checksum 压缩包 SHA-256
 * @param size     压缩包大小
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdoptiumPackageVO(
        String name,
        String link,
        String checksum,
        Long size
) {}