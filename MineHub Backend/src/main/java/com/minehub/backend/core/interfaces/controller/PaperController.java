package com.minehub.backend.core.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.core.application.service.PaperService;
import com.minehub.backend.core.interfaces.dto.PaperDownloadDTO;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import com.minehub.backend.core.interfaces.vo.PaperProjectVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 提供 Paper 核心相关接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/core/paper")
public class PaperController {

    private final PaperService paperService;  // Paper 服务

    /**
     * 获取 Paper 项目及版本信息
     *
     * @return Paper 项目及版本信息
     */
    @GetMapping("/versions")
    public Result<PaperProjectVO> getVersions() { return Result.success(paperService.getVersions()); }

    /**
     * 下载指定版本的 Paper 核心
     *
     * @param dto           下载请求参数
     * @return              保存后的核心信息
     * @throws IOException  下载或保存文件失败
     */
    @PostMapping("/downloads")
    public Result<CoreVO> download(@Valid @RequestBody PaperDownloadDTO dto) throws IOException {
        return Result.success(paperService.download(dto));
    }
}