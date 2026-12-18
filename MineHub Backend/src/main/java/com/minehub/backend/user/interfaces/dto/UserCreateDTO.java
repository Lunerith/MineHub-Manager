package com.minehub.backend.user.interfaces.dto;

import com.minehub.backend.user.infrastructure.constants.UserConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定义创建用户请求参数
 *
 * @param username      登录账号
 * @param password      登录密码
 * @param nickname      用户昵称
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record UserCreateDTO(

        @NotBlank
        @Size(max = UserConstants.USERNAME_MAX_LENGTH)
        String username,

        @NotBlank
        @Size(min = UserConstants.PASSWORD_MIN_LENGTH, max = UserConstants.PASSWORD_MAX_LENGTH)
        String password,

        @Size(max = UserConstants.NICKNAME_MAX_LENGTH)
        String nickname
) {}
