package com.minehub.backend.auth.interfaces.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定义修改密码请求参数
 *
 * @param oldPassword 原密码
 * @param newPassword 新密码
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record PasswordUpdateDTO(

        @NotBlank
        @Size(max = 128)
        String oldPassword,

        @NotBlank
        @Size(min = 8, max = 128)
        String newPassword
) {}