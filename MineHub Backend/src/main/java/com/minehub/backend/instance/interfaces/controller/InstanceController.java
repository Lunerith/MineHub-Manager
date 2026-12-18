package com.minehub.backend.instance.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.instance.application.service.InstanceService;
import com.minehub.backend.instance.interfaces.dto.InstanceCreateDTO;
import com.minehub.backend.instance.interfaces.dto.InstanceUpdateDTO;
import com.minehub.backend.instance.interfaces.vo.InstanceVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * 提供服务器实例管理接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/instance")
public class InstanceController {

    private final InstanceService instanceService;  // 实例服务

    /** 获取实例列表 */
    @GetMapping
    public Result<List<InstanceVO>> getList() { return Result.success(instanceService.getList()); }

    /**
     * 获取实例详情
     *
     * @param id 实例 ID
     * @return   实例信息
     */
    @GetMapping("/{id}")
    public Result<InstanceVO> getDetail(@PathVariable Long id) { return Result.success(instanceService.getDetail(id)); }

    /**
     * 创建实例并复制核心文件
     *
     * @param dto          实例创建请求
     * @return             创建后的实例信息
     * @throws IOException 目录或文件操作失败
     */
    @PostMapping
    public Result<InstanceVO> create(@Valid @RequestBody InstanceCreateDTO dto) throws IOException {
        return Result.success(instanceService.create(dto));
    }

    /**
     * 更新实例名称, 端口和备注
     *
     * @param id           实例 ID
     * @param dto          实例更新请求
     * @return             更新后的实例信息
     * @throws IOException 配置文件写入失败
     */
    @PatchMapping("/{id}")
    public Result<InstanceVO> update(@PathVariable Long id, @Valid @RequestBody InstanceUpdateDTO dto) throws IOException {
        return Result.success(instanceService.update(id, dto));
    }

    /**
     * 删除实例记录和实例目录
     *
     * @param id           实例 ID
     * @return             操作结果
     * @throws IOException 目录操作失败
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) throws IOException {
        instanceService.delete(id);
        return Result.success();
    }
}
