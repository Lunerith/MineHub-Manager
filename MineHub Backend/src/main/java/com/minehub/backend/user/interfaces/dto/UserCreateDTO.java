package com.minehub.backend.user.interfaces.dto;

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
        @Size(max = 64)
        String username,

        @NotBlank
        @Size(min = 8, max = 128)
        String password,

        @Size(max = 64)
        String nickname
) {}