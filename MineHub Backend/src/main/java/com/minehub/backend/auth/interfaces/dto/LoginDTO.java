package com.minehub.backend.auth.interfaces.dto;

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
        @Size(max = 64)
        String username,

        @NotBlank
        @Size(max = 128)
        String password
) {}