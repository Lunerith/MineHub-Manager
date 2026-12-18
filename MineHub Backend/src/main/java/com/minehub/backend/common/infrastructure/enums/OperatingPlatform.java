package com.minehub.backend.common.infrastructure.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Locale;

/**
 * 统一操作系统标识
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@RequiredArgsConstructor
public enum OperatingPlatform {

    WINDOWS("windows"),
    LINUX("linux");

    private final String code;

    /**
     * 按标准编码查找, 未支持的操作系统返回 null
     *
     * @param code 标准编码
     */
    public static OperatingPlatform fromCode(String code) {
        for (OperatingPlatform item : values()) {
            if (item.code.equals(code)) return item;
        }
        return null;
    }

    /**
     * 将 JVM 提供的操作系统名称转换为标准标识
     *
     * @param name 原始名称
     */
    public static OperatingPlatform fromName(String name) {
        if (name == null) return null;
        String value = name.toLowerCase(Locale.ROOT);
        if (value.startsWith("windows")) return WINDOWS;
        return fromCode(value);
    }
}
