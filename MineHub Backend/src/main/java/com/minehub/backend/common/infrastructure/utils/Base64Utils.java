package com.minehub.backend.common.infrastructure.utils;

import lombok.experimental.UtilityClass;

import java.util.Base64;

/**
 * 提供 Base64 编解码功能
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class Base64Utils {

    /**
     * 编码字节数组
     *
     * @param value     字节数组
     * @return Base64   字符串
     */
    public String encode(byte[] value) { return Base64.getUrlEncoder().withoutPadding().encodeToString(value); }

    /**
     * 解码 Base64 字符串
     *
     * @param value     Base64 字符串
     * @return          字节数组
     */
    public byte[] decode(String value) { return Base64.getUrlDecoder().decode(value); }
}
