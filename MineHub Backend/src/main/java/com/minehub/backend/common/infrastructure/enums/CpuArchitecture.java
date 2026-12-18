package com.minehub.backend.common.infrastructure.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Locale;

/**
 * 统一处理器架构标识
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@RequiredArgsConstructor
public enum CpuArchitecture {

    X64("x64"),
    AARCH64("aarch64");

    private final String code;

    /**
     * 按标准编码查找, 未支持的处理器架构返回 null
     *
     * @param code 标准编码
     */
    public static CpuArchitecture fromCode(String code) {
        for (CpuArchitecture item : values()) {
            if (item.code.equals(code)) return item;
        }
        return null;
    }

    /**
     * 将 JVM 提供的处理器架构名称转换为标准标识
     *
     * @param name 原始名称
     */
    public static CpuArchitecture fromName(String name) {
        if (name == null) return null;
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64" -> X64;
            case "aarch64", "arm64" -> AARCH64;
            default -> null;
        };
    }
}
