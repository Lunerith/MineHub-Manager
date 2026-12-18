package com.minehub.backend.auth.interfaces.dto;

import com.minehub.backend.user.infrastructure.constants.UserConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定义用户登录请求参数
 *
 * @param username 登录账号
 * @param password 登录密码
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record LoginDTO(

        @NotBlank
        @Size(max = UserConstants.USERNAME_MAX_LENGTH)
        String username,

        @NotBlank
        @Size(max = UserConstants.PASSWORD_MAX_LENGTH)
        String password
) {}
