package com.minehub.backend.core.interfaces.vo;

import lombok.Builder;

import java.time.LocalDateTime;

/**
 * 定义核心响应数据
 *
 * @param id          核心 ID
 * @param coreType    核心类型
 * @param version     Minecraft 版本
 * @param buildNumber 构建编号
 * @param fileName    本地文件名
 * @param fileSize    文件大小, 单位为字节
 * @param remark      核心备注
 * @param createTime  创建时间
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Builder
public record CoreVO(
        Long id,
        String coreType,
        String version,
        Integer buildNumber,
        String fileName,
        Long fileSize,
        String remark,
        LocalDateTime createTime
) {}
