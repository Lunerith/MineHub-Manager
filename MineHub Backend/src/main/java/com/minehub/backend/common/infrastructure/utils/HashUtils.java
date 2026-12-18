package com.minehub.backend.common.infrastructure.utils;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * 提供文件哈希计算和校验功能
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class HashUtils {

    private static final Pattern SHA256_PATTERN = Pattern.compile("[0-9a-fA-F]{64}");

    /** 为每次文件读写创建独立的 SHA-256 摘要 */
    public MessageDigest newSha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("当前环境不支持 SHA-256", exception); }
    }

    /**
     * 校验 SHA-256 十六进制格式
     *
     * @param value 待校验的哈希值
     */
    public boolean isSha256(String value) {
        return value != null && SHA256_PATTERN.matcher(value).matches();
    }

    /**
     * 计算文件的 SHA-256
     *
     * @param file          文件路径
     * @return              SHA-256 十六进制字符串
     * @throws IOException  读取文件失败
     */
    public String sha256(Path file) throws IOException {
        MessageDigest digest = newSha256();
        try (var output = new DigestOutputStream(OutputStream.nullOutputStream(), digest)) {
            Files.copy(file, output);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * 校验文件的 SHA-256
     *
     * @param file          文件路径
     * @param expected      预期的 SHA-256
     * @return              哈希是否一致
     * @throws IOException  读取文件失败
     */
    public boolean matchesSha256(Path file, String expected) throws IOException {
        if (expected == null) return false;
        return sha256(file).equalsIgnoreCase(expected);
    }
}
