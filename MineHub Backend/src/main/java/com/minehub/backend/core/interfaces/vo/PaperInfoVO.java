package com.minehub.backend.core.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 定义 PaperMC 项目信息
 *
 * @param id   项目标识
 * @param name 项目名称
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaperInfoVO(String id, String name) {}