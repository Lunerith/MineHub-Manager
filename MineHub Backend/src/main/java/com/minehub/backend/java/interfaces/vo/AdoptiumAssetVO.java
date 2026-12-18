package com.minehub.backend.java.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 定义 Adoptium 构建响应
 *
 * @param binary  二进制构建信息
 * @param version Java 版本信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdoptiumAssetVO(AdoptiumBinaryVO binary, AdoptiumVersionVO version) {}