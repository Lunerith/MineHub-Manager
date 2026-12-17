package com.minehub.backend.user.interfaces.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定义更新用户请求参数
 *
 * @param nickname 用户昵称
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public record UserUpdateDTO(

        @NotBlank
        @Size(max = 64)
        String nickname
) {}