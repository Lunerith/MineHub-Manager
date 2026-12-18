package com.minehub.backend.auth.interfaces.vo;

import com.minehub.backend.user.interfaces.vo.UserVO;

/**
 * 定义用户登录响应数据
 *
 * @param token 登录令牌
 * @param user  用户信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record LoginVO(
        String token,
        UserVO user
) {}