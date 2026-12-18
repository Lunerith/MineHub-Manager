package com.minehub.backend;

import com.minehub.backend.common.infrastructure.properties.PasswordProperties;
import com.minehub.backend.common.infrastructure.security.PasswordHasher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证密码哈希和校验
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class PasswordHasherTests {

    private final PasswordHasher hasher = new PasswordHasher(
            new PasswordProperties("PBKDF2WithHmacSHA256", "PBKDF2-HMAC-SHA256", 1000, 16, 256));

    /** 验证随机盐和密码校验 */
    @Test
    void hashesAndVerifiesPasswords() {
        String first = hasher.encode("password1");
        String second = hasher.encode("password1");

        assertNotEquals(first, second);
        assertTrue(hasher.matches("password1", first));
        assertFalse(hasher.matches("password2", first));
        assertFalse(hasher.matches("password1", "invalid"));
        assertFalse(hasher.matches(null, first));
    }
}
