package com.minehub.backend.system.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.system.application.service.SystemService;
import com.minehub.backend.system.interfaces.vo.SystemVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供系统信息接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/system")
public class SystemController {

    private final SystemService systemService;  // 系统服务

    /** 获取系统基础信息 */
    @GetMapping
    public Result<SystemVO> getSystemInfo() { return Result.success(systemService.getSystemInfo()); }
}
