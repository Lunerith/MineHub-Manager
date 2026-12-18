package com.minehub.backend.core.application.service;

import com.minehub.backend.common.application.NetworkService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.application.assembler.CoreAssembler;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.core.infrastructure.persistence.mapper.CoreMapper;
import com.minehub.backend.core.interfaces.dto.PaperDownloadDTO;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import com.minehub.backend.core.interfaces.vo.PaperBuildVO;
import com.minehub.backend.core.interfaces.vo.PaperDownloadVO;
import com.minehub.backend.core.interfaces.vo.PaperProjectVO;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;

/**
 * 提供 Paper 核心服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class PaperService {

    private final CoreMapper coreMapper;                  // 核心数据访问
    private final NetworkService networkService;          // 网络服务
    private final MineHubProperties mineHubProperties;    // 项目配置
    private static final String PAPER_PROJECT_URL = "https://fill.papermc.io/v3/projects/paper";
    private static final String PAPER_BUILDS_URL = PAPER_PROJECT_URL + "/versions/{version}/builds";

    /**
     * 获取 Paper 项目及版本信息
     *
     * @return Paper 项目及版本信息
     */
    public PaperProjectVO getVersions() {
        PaperProjectVO response;

        try { response = networkService.get(PAPER_PROJECT_URL, PaperProjectVO.class); }
        catch (RestClientException exception) { throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "获取 Paper 版本列表失败"); }

        if (response == null || response.versions() == null) {
            throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "Paper 版本列表响应无效");
        }

        return response;
    }

    /**
     * 下载指定版本的最新稳定构建
     *
     * @param dto           Paper 核心下载请求参数
     * @return              保存后的核心信息
     * @throws IOException  下载或保存文件失败
     */
    public CoreVO download(PaperDownloadDTO dto) throws IOException {
        String version = dto.version();

        // 限制版本格式, 避免版本参数影响文件路径
        if (version == null || !version.matches("[0-9][A-Za-z0-9._-]{0,63}")) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Paper 版本格式无效");
        }

        String buildsUrl = UriComponentsBuilder.fromUriString(PAPER_BUILDS_URL).buildAndExpand(version).encode().toUriString();
        PaperBuildVO[] builds;

        try { builds = networkService.get(buildsUrl, PaperBuildVO[].class); }
        catch (RestClientException exception) { throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "获取 Paper 构建信息失败"); }
        if (builds == null) throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "Paper 构建信息响应无效");

        // 选择构建编号最大的稳定构建
        PaperBuildVO build = Arrays.stream(builds)
                .filter(item -> item != null && "STABLE".equals(item.channel()))
                .max(Comparator.comparingInt(PaperBuildVO::id))
                .orElseThrow(() -> new BusinessException(ResultCode.NOT_FOUND, "该 Paper 版本没有稳定构建"));
        PaperDownloadVO download = build.downloads() == null ? null : build.downloads().server();
        Path target = getTarget(version, download, build);

        try { networkService.download(download.url(), target, download.checksums().sha256()); }
        catch (FileAlreadyExistsException exception) { throw new BusinessException(ResultCode.CONFLICT, "该 Paper 核心文件已存在"); }

        CoreEntity entity;
        try {
            // 文件下载并校验成功后保存核心记录
            Path dataDirectory = mineHubProperties.getDataDirectory();
            entity = CoreEntity.builder()
                    .coreType("PAPER")
                    .version(version)
                    .buildNumber(build.id())
                    .fileName(target.getFileName().toString())
                    .fileSize(Files.size(target))
                    .filePath(dataDirectory.relativize(target).toString())
                    .sha256(download.checksums().sha256())
                    .build();

            if (coreMapper.insert(entity) != 1) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "核心信息保存失败");
        } catch (IOException | RuntimeException exception) {
            // 保存记录失败时清理本次下载的文件
            try { Files.deleteIfExists(target); }
            catch (IOException cleanupException) { exception.addSuppressed(cleanupException); }
            throw exception;
        }
        return CoreAssembler.toVO(entity);
    }

    /**
     * 校验 Paper 下载信息并生成目标文件路径
     *
     * @param version  Paper 版本
     * @param download 文件下载信息
     * @param build    构建信息
     * @return         目标文件路径
     */
    private @NonNull Path getTarget(String version, PaperDownloadVO download, PaperBuildVO build) {
        if (download == null || download.url() == null || download.url().isBlank()
                || download.checksums() == null
                || download.checksums().sha256() == null
                || download.checksums().sha256().isBlank()) {
            throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "Paper 下载信息不完整");
        }

        String fileName = "paper-" + version + "-" + build.id() + ".jar";
        return mineHubProperties.getDataDirectory().resolve("cores").resolve("paper").resolve(fileName);
    }
}