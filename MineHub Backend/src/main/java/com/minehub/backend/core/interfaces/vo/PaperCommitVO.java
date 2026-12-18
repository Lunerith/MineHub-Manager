package com.minehub.backend.core.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 定义 PaperMC 构建关联的提交信息
 *
 * @param sha     提交哈希
 * @param time    提交时间
 * @param message 提交说明
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaperCommitVO(
        String sha,
        String time,
        String message
) {}