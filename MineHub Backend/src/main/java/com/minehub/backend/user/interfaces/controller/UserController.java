package com.minehub.backend.user.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.user.application.service.UserService;
import com.minehub.backend.user.interfaces.dto.UserCreateDTO;
import com.minehub.backend.user.interfaces.dto.UserUpdateDTO;
import com.minehub.backend.user.interfaces.vo.UserVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供用户相关接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/user")
public class UserController {

    private final UserService userService;

    /**
     * 创建用户
     *
     * @param dto   创建用户请求参数
     * @return      用户信息
     */
    @PostMapping
    public Result<UserVO> createUser(@Valid @RequestBody UserCreateDTO dto) {
        return Result.success(userService.create(dto));
    }

    /**
     * 获取当前登录用户信息
     *
     * @return 当前用户信息
     */
    @GetMapping("/current")
    public Result<UserVO> getCurrentUser() {
        return Result.success(userService.getCurrentUser());
    }

    /**
     * 更新当前用户昵称
     *
     * @param dto   更新用户请求参数
     * @return      更新后的用户信息
     */
    @PatchMapping("/current")
    public Result<UserVO> updateCurrentUser(@Valid @RequestBody UserUpdateDTO dto) {
        return Result.success(userService.updateCurrentUser(dto));
    }
}