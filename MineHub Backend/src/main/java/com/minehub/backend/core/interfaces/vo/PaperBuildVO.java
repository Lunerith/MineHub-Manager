package com.minehub.backend.core.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 定义 PaperMC 构建信息响应
 *
 * @param id        构建编号
 * @param time      构建时间
 * @param channel   构建渠道
 * @param commits   构建关联的提交信息
 * @param downloads 构建文件集合
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record PaperBuildVO(
        int id,
        String time,
        String channel,
        List<PaperCommitVO> commits,
        PaperDownloadsVO downloads
) {}