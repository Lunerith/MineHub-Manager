package com.minehub.backend.system.interfaces.vo;

/**
 * 定义操作系统信息
 *
 * @param hostname              主机名
 * @param osName                操作系统名称
 * @param osVersion             操作系统版本
 * @param osDistribution        Linux 发行版名称
 * @param osDistributionVersion Linux 发行版版本
 * @param osArch                原始系统架构
 * @param platform              统一后的系统标识
 * @param architecture          统一后的架构标识
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record OsInfoVO(
        String hostname,
        String osName,
        String osVersion,
        String osDistribution,
        String osDistributionVersion,
        String osArch,
        String platform,
        String architecture
) {}