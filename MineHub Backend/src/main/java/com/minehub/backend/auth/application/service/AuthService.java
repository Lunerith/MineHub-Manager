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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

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

    // 单账户模式下串行提交凭据变更和会话变更, 密码计算在锁外完成
    private final Object sessionLock = new Object();

    /**
     * 校验账号密码并登录
     *
     * @param dto 登录请求参数
     * @return    登录令牌和用户信息
     */
    public LoginVO login(LoginDTO dto) {
        // 查询用户并校验密码
        UserEntity entity = userService.findByUsername(dto.username());
        if (entity == null || !passwordHasher.matches(dto.password(), entity.getPassword())) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "账号或密码错误");
        }

        synchronized (sessionLock) {
            userService.recordLogin(entity);
            StpUtil.login(entity.getId());
            return new LoginVO(StpUtil.getTokenValue(), UserAssembler.toVO(entity));
        }
    }

    /** 退出当前登录会话 */
    public void logout() { StpUtil.logout(); }

    /**
     * 修改当前用户密码
     *
     * @param dto 修改密码请求参数
     */
    public void updatePassword(PasswordUpdateDTO dto) {
        UserEntity entity = userService.requireCurrentUser();

        // 校验原密码
        if (!passwordHasher.matches(dto.oldPassword(), entity.getPassword())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "原密码错误");
        }

        // 仅在密码未被其他请求修改时保存新密码
        String newPasswordHash = passwordHasher.encode(dto.newPassword());
        synchronized (sessionLock) {
            userService.updatePassword(entity, newPasswordHash);
            StpUtil.logout(entity.getId());
        }
    }
}
