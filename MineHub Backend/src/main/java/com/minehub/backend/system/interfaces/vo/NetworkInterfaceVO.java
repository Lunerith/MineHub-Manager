package com.minehub.backend.system.interfaces.vo;

import java.util.List;

/**
 * 定义网卡信息
 *
 * @param name          网卡名称
 * @param displayName   网卡显示名称
 * @param ipv4Addresses IPv4 地址列表
 * @param ipv6Addresses IPv6 地址列表
 * @param loopback      是否为回环网卡
 * @param virtual       是否为虚拟网卡
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record NetworkInterfaceVO(
        String name,
        String displayName,
        List<String> ipv4Addresses,
        List<String> ipv6Addresses,
        boolean loopback,
        boolean virtual
) {}