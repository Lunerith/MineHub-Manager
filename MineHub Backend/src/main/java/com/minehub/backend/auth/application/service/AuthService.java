package com.minehub.backend.auth.application.service;

import cn.dev33.satoken.stp.StpUtil;
import com.minehub.backend.auth.interfaces.dto.LoginDTO;
import com.minehub.backend.auth.interfaces.dto.PasswordUpdateDTO;
import com.minehub.backend.auth.interfaces.vo.LoginVO;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.security.PasswordHasher;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.user.application.assembler.UserAssembler;
import com.minehub.backend.user.application.service.UserService;
import com.minehub.backend.user.infrastructure.persistence.entity.UserEntity;
import com.minehub.backend.user.interfaces.dto.UserCreateDTO;
import com.minehub.backend.user.interfaces.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 用户认证服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserService userService;          // 用户服务
    private final PasswordHasher passwordHasher;    // 密码哈希

    /**
     * 注册用户
     *
     * @param dto 注册用户请求参数
     * @return    注册后的用户信息
     */
    public UserVO register(UserCreateDTO dto) { return userService.create(dto); }

    /**
     * 校验账号密码并登录
     *
     * @param dto 登录请求参数
     * @return    登录令牌和用户信息
     */
    public LoginVO login(LoginDTO dto) {
        // 查询用户并校验密码
        UserEntity entity = userService.lambdaQuery().eq(UserEntity::getUsername, dto.username()).one();
        if (entity == null || !passwordHasher.matches(dto.password(), entity.getPassword())) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "账号或密码错误");
        }

        // 更新最近登录时间
        LocalDateTime now = LocalDateTime.now();
        boolean updated = userService.lambdaUpdate()
                .eq(UserEntity::getId, entity.getId())
                .set(UserEntity::getLastLoginTime, now)
                .set(UserEntity::getUpdateTime, now)
                .update();
        if (!updated) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "登录时间更新失败");

        // 建立登录状态并返回用户信息
        entity.setLastLoginTime(now);
        StpUtil.login(entity.getId());
        return new LoginVO(StpUtil.getTokenValue(), UserAssembler.toVO(entity));
    }

    /**
     * 修改当前用户密码
     *
     * @param dto 修改密码请求参数
     */
    public void updatePassword(PasswordUpdateDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();
        UserEntity entity = userService.getById(userId);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "当前账号不存在");

        // 校验原密码
        if (!passwordHasher.matches(dto.oldPassword(), entity.getPassword())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "原密码错误");
        }

        // 仅在密码未被其他请求修改时保存新密码
        String newPasswordHash = passwordHasher.encode(dto.newPassword());
        boolean updated = userService.lambdaUpdate()
                .eq(UserEntity::getId, userId)
                .eq(UserEntity::getPassword, entity.getPassword())
                .set(UserEntity::getPassword, newPasswordHash)
                .set(UserEntity::getUpdateTime, LocalDateTime.now())
                .update();
        if (!updated) throw new BusinessException(ResultCode.CONFLICT, "密码已发生变化, 请重新登录");

        // 使该账号的登录状态失效
        StpUtil.logout(userId);
    }
}
