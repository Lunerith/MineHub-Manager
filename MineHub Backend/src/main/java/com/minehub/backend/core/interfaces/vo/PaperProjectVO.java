package com.minehub.backend.core.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/**
 * 定义 PaperMC 项目接口响应
 *
 * @param project  项目信息
 * @param versions 按版本组分类的版本列表
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaperProjectVO(PaperInfoVO project, Map<String, List<String>> versions) {}