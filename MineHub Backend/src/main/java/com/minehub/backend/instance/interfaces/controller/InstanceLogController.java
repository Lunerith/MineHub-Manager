package com.minehub.backend.instance.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.interfaces.vo.InstanceLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供实例日志查询接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/instance/{id}/logs")
public class InstanceLogController {

    private final InstanceLogService logService;  // 实例日志服务

    /**
     * 获取实例内存中保留的最近日志
     *
     * @param id 实例 ID
     * @return   最近日志行
     */
    @GetMapping
    public Result<InstanceLogVO> getLogs(@PathVariable Long id) {
        return Result.success(logService.getLogs(id));
    }
}
