package com.minehub.backend.system.interfaces.vo;

/**
 * 定义硬件基础信息
 *
 * @param cpuModel          CPU 型号
 * @param physicalCores     物理核心数
 * @param logicalProcessors 逻辑处理器数量
 * @param totalMemory       可见内存总量, 单位为字节
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record HardwareInfoVO(
        String cpuModel,
        Integer physicalCores,
        Integer logicalProcessors,
        Long totalMemory
) {}