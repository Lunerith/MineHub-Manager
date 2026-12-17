package com.minehub.backend.common.infrastructure.security;

import com.minehub.backend.common.infrastructure.properties.PasswordProperties;
import com.minehub.backend.common.infrastructure.utils.Base64Utils;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * 提供密码哈希和密码校验功能
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class PasswordHasher {

    private final PasswordProperties properties;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /**
     * 生成密码哈希
     *
     * @param rawPassword   明文密码
     * @return              密码哈希
     */
    public String encode(@NonNull CharSequence rawPassword) {
        byte[] salt = new byte[properties.saltLength()];
        SECURE_RANDOM.nextBytes(salt);
        byte[] hash = deriveKey(rawPassword.toString().toCharArray(), salt, properties.iterations());
        return String.join("$",
                properties.format(),
                String.valueOf(properties.iterations()),
                Base64Utils.encode(salt),
                Base64Utils.encode(hash)
        );
    }

    /**
     * 校验密码是否匹配
     *
     * @param rawPassword       明文密码
     * @param encodedPassword   已保存的密码哈希
     * @return                  布尔值
     */
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null) return false;
        String[] parts = encodedPassword.split("\\$", -1);

        if (parts.length != 4 || !properties.format().equals(parts[0])) return false;
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64Utils.decode(parts[2]);
            byte[] expectedHash = Base64Utils.decode(parts[3]);
            byte[] actualHash = deriveKey(rawPassword.toString().toCharArray(), salt, iterations);
            return MessageDigest.isEqual(actualHash, expectedHash);
        } catch (IllegalArgumentException exception) { return false; }
    }

    /**
     * 根据密码和盐生成哈希值
     *
     * @param password      密码字符
     * @param salt          盐
     * @param iterations    迭代次数
     * @return              哈希值
     */
    private byte[] deriveKey(char[] password, byte[] salt, int iterations) {
        PBEKeySpec keySpec = new PBEKeySpec(password, salt, iterations, properties.keyLength());
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(properties.algorithm());
            return factory.generateSecret(keySpec).getEncoded();
        }
        catch (GeneralSecurityException exception) { throw new IllegalStateException("用户密码加密异常", exception); }
        finally { keySpec.clearPassword(); }
    }
}
