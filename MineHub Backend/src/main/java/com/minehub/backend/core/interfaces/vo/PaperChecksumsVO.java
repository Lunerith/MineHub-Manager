package com.minehub.backend.core.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 定义 PaperMC 文件哈希信息
 *
 * @param sha256 文件的 SHA-256
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaperChecksumsVO(String sha256) {}