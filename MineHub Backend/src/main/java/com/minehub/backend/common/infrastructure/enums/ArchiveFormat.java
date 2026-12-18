package com.minehub.backend.common.infrastructure.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Locale;

/**
 * 识别支持的压缩包格式和扩展名
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@RequiredArgsConstructor
public enum ArchiveFormat {

    ZIP(".zip"),
    TAR_GZ(".tar.gz");

    private final String extension;

    /**
     * 按扩展名识别格式, 未支持的扩展名返回 null
     *
     * @param code 扩展名
     */
    public static ArchiveFormat fromCode(String code) {
        if (".tgz".equals(code)) return TAR_GZ;
        for (ArchiveFormat format : values()) {
            if (format.extension.equals(code)) return format;
        }
        return null;
    }

    /**
     * 识别包含多段扩展名的压缩包
     *
     * @param fileName 文件名
     */
    public static ArchiveFormat fromFileName(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(TAR_GZ.extension)) return TAR_GZ;
        int index = name.lastIndexOf('.');
        return index < 0 ? null : fromCode(name.substring(index));
    }
}
