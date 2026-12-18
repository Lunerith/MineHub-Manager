package com.minehub.backend.system.interfaces.vo;

import java.util.List;

/**
 * 定义系统信息响应
 *
 * @param system            操作系统信息
 * @param hardware          硬件信息
 * @param networkInterfaces 网卡信息列表
 * @param application       MineHub 运行信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record SystemVO(
        OsInfoVO system,
        HardwareInfoVO hardware,
        List<NetworkInterfaceVO> networkInterfaces,
        ApplicationInfoVO application
) {}