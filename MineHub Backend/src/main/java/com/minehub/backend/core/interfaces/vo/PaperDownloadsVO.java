package com.minehub.backend.core.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 定义 PaperMC 构建文件集合
 *
 * @param server 默认服务端文件
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaperDownloadsVO(
        @JsonProperty("server:default")
        PaperDownloadVO server
) {}