package com.minehub.backend.setup.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.setup.application.service.SetupService;
import com.minehub.backend.setup.interfaces.vo.SetupStatusVO;
import com.minehub.backend.user.interfaces.dto.UserCreateDTO;
import com.minehub.backend.user.interfaces.vo.UserVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供系统初始化接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/setup")
public class SetupController {

    private final SetupService setupService;  // 系统初始化服务

    /**
     * 查询系统初始化状态
     *
     * @return 系统初始化状态
     */
    @GetMapping("/status")
    public Result<SetupStatusVO> getStatus() {
        return Result.success(setupService.getStatus());
    }

    /**
     * 初始化管理员账户
     *
     * @param dto 管理员账户参数
     * @return    创建后的管理员信息
     */
    @PostMapping
    public Result<UserVO> initialize(@Valid @RequestBody UserCreateDTO dto) {
        return Result.success(setupService.initialize(dto));
    }
}