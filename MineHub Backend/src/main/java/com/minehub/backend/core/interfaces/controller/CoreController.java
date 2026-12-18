package com.minehub.backend.core.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.core.interfaces.dto.CoreUpdateDTO;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * 提供核心管理接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/core")
public class CoreController {

    private final CoreService coreService;  // 核心服务

    /** 获取核心列表 */
    @GetMapping
    public Result<List<CoreVO>> getList() { return Result.success(coreService.getList()); }

    /**
     * 获取核心详情
     *
     * @param id 核心 ID
     * @return   核心信息
     */
    @GetMapping("/{id}")
    public Result<CoreVO> getDetail(@PathVariable Long id) { return Result.success(coreService.getDetail(id)); }

    /**
     * 删除核心和对应文件
     *
     * @param id           核心 ID
     * @return             操作结果
     * @throws IOException 文件操作失败
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) throws IOException {
        coreService.delete(id);
        return Result.success();
    }

    /**
     * 更新核心文件名和备注
     *
     * @param id           核心 ID
     * @param dto          核心更新请求
     * @return             更新后的核心信息
     * @throws IOException 文件操作失败
     */
    @PatchMapping("/{id}")
    public Result<CoreVO> update(@PathVariable Long id, @Valid @RequestBody CoreUpdateDTO dto) throws IOException {
        return Result.success(coreService.update(id, dto));
    }
}
