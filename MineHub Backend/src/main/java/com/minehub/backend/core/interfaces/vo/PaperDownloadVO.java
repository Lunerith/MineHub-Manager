package com.minehub.backend.core.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 定义 PaperMC 文件下载信息
 *
 * @param name      文件名称
 * @param checksums 文件哈希
 * @param size      文件大小, 单位为字节
 * @param url       下载地址
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaperDownloadVO(
        String name,
        PaperChecksumsVO checksums,
        long size,
        String url
) {}