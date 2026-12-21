package com.minehub.backend.backup.interfaces.controller;

import com.minehub.backend.backup.application.assembler.BackupAssembler;
import com.minehub.backend.backup.application.service.BackupService;
import com.minehub.backend.backup.interfaces.dto.BackupCreateDTO;
import com.minehub.backend.backup.interfaces.dto.BackupRestoreDTO;
import com.minehub.backend.backup.interfaces.vo.BackupVO;
import com.minehub.backend.backup.interfaces.vo.BackupTaskVO;
import com.minehub.backend.common.interfaces.results.Result;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * 提供独立备份模块的实例备份与恢复接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
public class BackupController {

    private final BackupService service;

    /**
     * 创建异步备份
     *
     * @param id  实例 ID
     * @param dto 备份备注
     */
    @PostMapping("/instance/{id}/backups")
    public Result<BackupTaskVO> create(@PathVariable Long id, @Valid @RequestBody(required = false) BackupCreateDTO dto) throws IOException {
        return Result.success(BackupAssembler.toVO(service.create(id, dto == null ? null : dto.remark())));
    }

    /**
     * 查询实例备份
     *
     * @param id   实例 ID
     * @param page 页码
     * @param size 每页数量
     */
    @GetMapping("/instance/{id}/backups")
    public Result<List<BackupVO>> list(@PathVariable Long id, @RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        return Result.success(service.list(id, page, size).stream().map(BackupAssembler::toVO).toList());
    }

    /**
     * 查询所有备份, 包括原实例已删除的记录
     *
     * @param page 页码
     * @param size 每页数量
     */
    @GetMapping("/backups")
    public Result<List<BackupVO>> listAll(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return Result.success(service.list(null, page, size).stream().map(BackupAssembler::toVO).toList());
    }

    /**
     * 下载备份归档
     *
     * @param id       备份 ID
     * @param response HTTP 响应
     */
    @GetMapping("/backups/{id}/download")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition", "attachment; filename=backup-" + id + ".zip");
        try { service.download(id, response.getOutputStream()); }
        catch (IOException | RuntimeException exception) {
            if (!response.isCommitted()) response.reset();
            throw exception;
        }
    }

    /**
     * 删除未被使用的备份
     *
     * @param id 备份 ID
     */
    @DeleteMapping("/backups/{id}")
    public Result<Void> delete(@PathVariable Long id) throws IOException {
        service.delete(id);
        return Result.success();
    }

    /**
     * 确认后提交完整替换恢复
     *
     * @param id  实例 ID
     * @param dto 恢复请求
     */
    @PostMapping("/instance/{id}/restores")
    public Result<BackupTaskVO> restore(@PathVariable Long id, @Valid @RequestBody BackupRestoreDTO dto) throws IOException {
        return Result.success(BackupAssembler.toVO(service.restore(id, dto.backupId())));
    }

    /**
     * 查询任务进度与错误信息
     *
     * @param id 任务 ID
     */
    @GetMapping("/backup-tasks/{id}")
    public Result<BackupTaskVO> task(@PathVariable Long id) { return Result.success(BackupAssembler.toVO(service.task(id))); }

    /**
     * 人工排查后重试中断恢复, 不绕过进程和目录检查
     *
     * @param id 任务 ID
     */
    @PostMapping("/backup-tasks/{id}/recover")
    public Result<BackupTaskVO> recover(@PathVariable Long id) {
        return Result.success(BackupAssembler.toVO(service.retryRecovery(id)));
    }
}
