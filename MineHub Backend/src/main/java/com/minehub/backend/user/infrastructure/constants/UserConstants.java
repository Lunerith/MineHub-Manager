package com.minehub.backend.user.infrastructure.constants;

import lombok.experimental.UtilityClass;

/**
 * 用户账号和密码长度约束
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class UserConstants {

    public static final int USERNAME_MAX_LENGTH = 64;     // 登录账号的最大长度
    public static final int NICKNAME_MAX_LENGTH = 64;     // 用户昵称的最大长度
    public static final int PASSWORD_MIN_LENGTH = 8;      // 创建账号和修改密码时新密码的最小长度
    public static final int PASSWORD_MAX_LENGTH = 128;    // 登录和设置密码时允许的最大长度
}
