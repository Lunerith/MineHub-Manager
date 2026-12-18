package com.minehub.backend.java.interfaces.controller;

import com.minehub.backend.common.interfaces.results.Result;
import com.minehub.backend.java.application.service.JavaRuntimeService;
import com.minehub.backend.java.interfaces.dto.JavaDownloadDTO;
import com.minehub.backend.java.interfaces.dto.JavaUpdateDTO;
import com.minehub.backend.java.interfaces.vo.JavaRuntimeVO;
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
 * 提供 Java 运行环境下载和管理接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@RestController
@RequiredArgsConstructor
@RequestMapping("/java")
public class JavaRuntimeController {

    private final JavaRuntimeService runtimeService;  // Java 运行环境服务

    /** 获取已安装的 Java 运行环境列表 */
    @GetMapping
    public Result<List<JavaRuntimeVO>> getList() { return Result.success(runtimeService.getList()); }

    /**
     * 下载并安装指定大版本的 Java 运行环境
     *
     * @param dto 下载请求
     * @return 安装后的运行环境信息
     * @throws IOException 下载或安装失败
     */
    @PostMapping("/downloads")
    public Result<JavaRuntimeVO> download(@Valid @RequestBody JavaDownloadDTO dto) throws IOException {
        return Result.success(runtimeService.download(dto));
    }

    /**
     * 获取 Java 运行环境详情
     *
     * @param id 运行环境 ID
     * @return 运行环境信息
     */
    @GetMapping("/{id}")
    public Result<JavaRuntimeVO> getDetail(@PathVariable Long id) {
        return Result.success(runtimeService.getDetail(id));
    }

    /**
     * 更新 Java 运行环境备注
     *
     * @param id  运行环境 ID
     * @param dto 备注更新请求
     * @return 更新后的运行环境信息
     */
    @PatchMapping("/{id}")
    public Result<JavaRuntimeVO> update(@PathVariable Long id, @Valid @RequestBody JavaUpdateDTO dto) {
        return Result.success(runtimeService.update(id, dto));
    }

    /**
     * 删除 Java 运行环境记录和对应的安装目录
     *
     * @param id 运行环境 ID
     * @return 删除结果
     * @throws IOException 目录操作失败
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) throws IOException {
        runtimeService.delete(id);
        return Result.success();
    }
}
