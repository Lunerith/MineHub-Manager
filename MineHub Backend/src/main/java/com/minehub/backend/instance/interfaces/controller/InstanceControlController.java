package com.minehub.backend.instance.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.instance.application.service.InstanceControlService;
import com.minehub.backend.instance.application.service.InstanceRecoveryService;
import com.minehub.backend.instance.interfaces.dto.InstanceCommandDTO;
import com.minehub.backend.instance.interfaces.dto.InstanceStoppedConfirmationDTO;
import com.minehub.backend.instance.interfaces.vo.InstanceVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 提供实例启停, 重启和命令发送接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/instance/{id}")
public class InstanceControlController {

    private final InstanceControlService controlService;  // 实例控制编排
    private final InstanceRecoveryService recoveryService;  // 运行保护解除

    /**
     * 异步启动实例
     *
     * @param id           实例 ID
     * @return             受理后的实例信息
     * @throws IOException 实例文件读取失败
     */
    @PostMapping("/start")
    public Result<InstanceVO> start(@PathVariable Long id) throws IOException {
        return Result.success(controlService.start(id));
    }

    /**
     * 异步停止实例
     *
     * @param id 实例 ID
     * @return   受理后的实例信息
     */
    @PostMapping("/stop")
    public Result<InstanceVO> stop(@PathVariable Long id) {
        return Result.success(controlService.stop(id));
    }

    /**
     * 异步重启实例
     *
     * @param id           实例 ID
     * @return             受理后的实例信息
     * @throws IOException 实例文件读取失败
     */
    @PostMapping("/restart")
    public Result<InstanceVO> restart(@PathVariable Long id) throws IOException {
        return Result.success(controlService.restart(id));
    }

    /**
     * 向运行中的实例发送命令
     *
     * @param id  实例 ID
     * @param dto 命令请求
     * @return    操作结果
     */
    @PostMapping("/command")
    public Result<Void> sendCommand(@PathVariable Long id, @Valid @RequestBody InstanceCommandDTO dto) {
        controlService.sendCommand(id, dto.command());
        return Result.success();
    }

    /**
     * 在用户核实原进程已退出后解除身份未确认保护
     *
     * @param id           实例 ID
     * @param dto          停止确认
     * @return             操作结果
     * @throws IOException 运行标记读取失败
     */
    @PostMapping("/confirm-stopped")
    public Result<Void> confirmStopped(@PathVariable Long id, @Valid @RequestBody InstanceStoppedConfirmationDTO dto) throws IOException {
        recoveryService.confirmStopped(id);
        return Result.success();
    }
}
