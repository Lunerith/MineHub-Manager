package com.minehub.backend.instance.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.instance.application.service.InstanceConfigService;
import com.minehub.backend.instance.interfaces.dto.EulaUpdateDTO;
import com.minehub.backend.instance.interfaces.dto.PropertiesUpdateDTO;
import com.minehub.backend.instance.interfaces.vo.InstanceConfigVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 提供实例配置文件管理接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/instance/{id}/config")
public class InstanceConfigController {

    private final InstanceConfigService configService;  // 实例配置服务

    /**
     * 读取实例配置
     *
     * @param id           实例 ID
     * @return             EULA 状态和配置键值
     * @throws IOException 文件读写失败
     */
    @GetMapping
    public Result<InstanceConfigVO> getConfig(@PathVariable Long id) throws IOException {
        return Result.success(configService.getConfig(id));
    }

    /**
     * 更新 EULA 同意状态
     *
     * @param id           实例 ID
     * @param dto          EULA 更新请求
     * @return             更新后的实例配置
     * @throws IOException 文件读写失败
     */
    @PatchMapping("/eula")
    public Result<InstanceConfigVO> updateEula(@PathVariable Long id, @Valid @RequestBody EulaUpdateDTO dto) throws IOException {
        return Result.success(configService.updateEula(id, dto));
    }

    /**
     * 合并更新服务端配置
     *
     * @param id           实例 ID
     * @param dto          配置合并请求
     * @return             更新后的实例配置
     * @throws IOException 文件读写失败
     */
    @PatchMapping("/properties")
    public Result<InstanceConfigVO> updateProperties(@PathVariable Long id, @Valid @RequestBody PropertiesUpdateDTO dto) throws IOException {
        return Result.success(configService.updateProperties(id, dto));
    }
}
