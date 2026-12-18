package com.minehub.backend.auth.interfaces.controller;

import com.minehub.backend.auth.application.service.AuthService;
import com.minehub.backend.auth.interfaces.dto.LoginDTO;
import com.minehub.backend.auth.interfaces.dto.PasswordUpdateDTO;
import com.minehub.backend.auth.interfaces.vo.LoginVO;
import com.minehub.backend.common.interfaces.results.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供身份认证相关接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;  // 身份认证服务

    /**
     * 用户登录
     *
     * @param dto 登录请求参数
     * @return    登录令牌和用户信息
     */
    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginDTO dto) { return Result.success(authService.login(dto)); }

    /** 退出当前登录会话 */
    @PostMapping("/logout")
    public Result<Void> logout() {
        authService.logout();
        return Result.success();
    }

    /**
     * 修改当前用户密码
     *
     * @param dto 修改密码请求参数
     * @return    操作结果
     */
    @PatchMapping("/password")
    public Result<Void> updatePassword(@Valid @RequestBody PasswordUpdateDTO dto) {
        authService.updatePassword(dto);
        return Result.success();
    }
}
