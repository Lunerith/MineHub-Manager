package com.minehub.backend.instance.interfaces.vo;

import java.util.List;

/**
 * 定义实例日志响应数据
 *
 * @param lines  内存中保留的最近日志行
 * @param notice 日志等待或连续性提示, 无提示时为 null
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record InstanceLogVO(List<String> lines, String notice) {}
