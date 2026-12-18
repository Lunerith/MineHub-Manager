package com.minehub.backend.core.application.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.application.assembler.CoreAssembler;
import com.minehub.backend.core.infrastructure.constants.CoreConstants;
import com.minehub.backend.core.infrastructure.client.PaperClient;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.core.infrastructure.persistence.mapper.CoreMapper;
import com.minehub.backend.core.interfaces.dto.PaperDownloadDTO;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import com.minehub.backend.core.interfaces.vo.PaperBuildVO;
import com.minehub.backend.core.interfaces.vo.PaperDownloadVO;
import com.minehub.backend.core.interfaces.vo.PaperProjectVO;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.regex.Pattern;

/**
 * 提供 Paper 核心服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class PaperService {

    private static final String STABLE_CHANNEL = "STABLE";
    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9][A-Za-z0-9._-]*");

    private final CoreMapper coreMapper;                  // 核心数据访问
    private final NetworkService networkService;          // 网络服务
    private final MineHubProperties mineHubProperties;    // 项目配置
    private final PaperClient paperClient;

    /** 获取 Paper 项目及版本信息 */
    public PaperProjectVO getVersions() { return paperClient.getVersions(); }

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
        if (version == null || version.length() > CoreConstants.VERSION_MAX_LENGTH || !VERSION_PATTERN.matcher(version).matches()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Paper 版本格式无效");
        }

        // 选择构建编号最大的稳定构建
        PaperBuildVO build = Arrays.stream(paperClient.getBuilds(version))
                .filter(item -> item != null && STABLE_CHANNEL.equals(item.channel()))
                .max(Comparator.comparingInt(PaperBuildVO::id))
                .orElseThrow(() -> new BusinessException(ResultCode.NOT_FOUND, "该 Paper 版本没有稳定构建"));
        PaperDownloadVO download = getDownload(build);
        Path target = getTarget(version, build.id());

        // 用户重命名后仍以构建编号判断是否已下载
        checkBuild(version, build.id());
        PathUtils.createDirectories(mineHubProperties.getDataDirectory(), target.getParent());
        try { networkService.download(download.url(), target, download.checksums().sha256()); }
        catch (FileAlreadyExistsException exception) { throw new BusinessException(ResultCode.CONFLICT, "该 Paper 核心文件已存在"); }

        CoreEntity entity;
        try {
            // 文件下载并校验成功后保存核心记录
            Path dataDirectory = mineHubProperties.getDataDirectory();
            entity = CoreAssembler.toPaperEntity(version, build.id(), dataDirectory.relativize(target),
                    Files.size(target), download.checksums().sha256());

            if (coreMapper.insert(entity) != 1) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "核心信息保存失败");
        } catch (IOException | RuntimeException exception) {
            // 保存记录失败时清理本次下载的文件
            try { Files.deleteIfExists(target); }
            catch (IOException cleanupException) { exception.addSuppressed(cleanupException); }
            if (exception instanceof DataAccessException) checkBuild(version, build.id());
            throw exception;
        }
        return CoreAssembler.toVO(entity);
    }

    /**
     * 防止重复下载已入库的构建
     *
     * @param version     Paper 版本
     * @param buildNumber 构建编号
     */
    private void checkBuild(String version, int buildNumber) {
        if (coreMapper.exists(Wrappers.<CoreEntity>lambdaQuery()
                .eq(CoreEntity::getCoreType, CoreConstants.PAPER)
                .eq(CoreEntity::getVersion, version)
                .eq(CoreEntity::getBuildNumber, buildNumber))) {
            throw new BusinessException(ResultCode.CONFLICT, "该 Paper 核心文件已存在");
        }
    }

    /**
     * 校验并获取服务端文件下载信息
     *
     * @param build 已选构建
     */
    private PaperDownloadVO getDownload(PaperBuildVO build) {
        PaperDownloadVO download = build.downloads() == null ? null : build.downloads().server();
        if (download == null || download.url() == null || download.url().isBlank()
                || download.checksums() == null
                || download.checksums().sha256() == null
                || download.checksums().sha256().isBlank()) {
            throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "Paper 下载信息不完整");
        }

        return download;
    }

    /**
     * 生成本地文件路径
     *
     * @param version     Paper 版本
     * @param buildNumber 构建编号
     */
    private Path getTarget(String version, int buildNumber) {
        String fileName = "paper-" + version + "-" + buildNumber + CoreConstants.JAR_EXTENSION;
        return mineHubProperties.getDataDirectory().resolve(CoreConstants.DIRECTORY).resolve("paper").resolve(fileName);
    }
}
