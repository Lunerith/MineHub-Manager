package com.minehub.backend.user.interfaces.vo;

import lombok.Builder;

import java.time.LocalDateTime;

/**
 * 定义用户响应数据
 *
 * @param id            用户 ID
 * @param username      登录账号
 * @param nickname      用户昵称
 * @param lastLoginTime 最近登录时间
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Builder
public record UserVO(
        Long id,
        String username,
        String nickname,
        LocalDateTime lastLoginTime
) {}