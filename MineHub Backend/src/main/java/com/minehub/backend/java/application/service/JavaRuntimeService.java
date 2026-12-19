package com.minehub.backend.java.application.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.minehub.backend.common.infrastructure.enums.CpuArchitecture;
import com.minehub.backend.common.infrastructure.enums.OperatingPlatform;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.utils.FileUtils;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.java.application.assembler.JavaRuntimeAssembler;
import com.minehub.backend.java.infrastructure.client.AdoptiumClient;
import com.minehub.backend.java.infrastructure.constants.JavaRuntimeConstants;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import com.minehub.backend.java.interfaces.dto.JavaDownloadDTO;
import com.minehub.backend.java.interfaces.dto.JavaUpdateDTO;
import com.minehub.backend.java.interfaces.vo.AdoptiumAssetVO;
import com.minehub.backend.java.interfaces.vo.JavaRuntimeVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 管理 Java 运行环境安装, 详情, 备注和删除
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class JavaRuntimeService {

    private final AdoptiumClient adoptiumClient;          // 上游构建查询
    private final JavaRuntimeInstaller installer;         // 运行环境安装和路径校验
    private final JavaRuntimeMapper runtimeMapper;        // 运行环境数据访问
    private final InstanceReferences instanceReferences;    // 协调实例资源引用
    private final MineHubProperties mineHubProperties;    // 项目配置

    /**
     * 下载并安装指定大版本的 Java 运行环境
     *
     * @param dto Java 运行环境下载请求
     * @return    保存后的运行环境信息
     * @throws IOException 下载, 解压或保存文件失败
     */
    public JavaRuntimeVO download(JavaDownloadDTO dto) throws IOException {
        Integer majorVersion = dto.majorVersion();

        if (majorVersion == null || majorVersion < JavaRuntimeConstants.MIN_MAJOR_VERSION
                || majorVersion > JavaRuntimeConstants.MAX_MAJOR_VERSION) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Java 版本无效");
        }

        // 使用运行 MineHub 后端的系统和架构
        OperatingPlatform platform = OperatingPlatform.fromName(System.getProperty("os.name"));
        CpuArchitecture architecture = CpuArchitecture.fromName(System.getProperty("os.arch"));
        if (platform == null || architecture == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "当前系统或架构暂不支持自动下载 Java");
        }

        // 查询当前系统对应的 JRE 构建
        AdoptiumAssetVO asset = adoptiumClient.getAsset(majorVersion, platform.getCode(), architecture.getCode());
        Path root = mineHubProperties.getDataDirectory();
        Path runtimes = PathUtils.createDirectories(root, root.resolve(JavaRuntimeConstants.DIRECTORY));
        Path target = runtimes.resolve(JavaRuntimeConstants.INSTALL_PREFIX + majorVersion + "-" + UUID.randomUUID());
        Path javaFile = installer.install(asset.binary(), target);

        // 安装成功后才接管目标目录, 保存失败仅清理本次安装
        JavaRuntimeEntity entity;
        try {
            entity = JavaRuntimeAssembler.toEntity(asset, root.relativize(javaFile).toString());
            if (runtimeMapper.insert(entity) != 1) {
                throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "Java 运行环境信息保存失败");
            }
        } catch (RuntimeException exception) {
            FileUtils.cleanupDirectory(target, exception);
            throw exception;
        }
        return JavaRuntimeAssembler.toVO(entity);
    }

    /**
     * 按 ID 查询已安装的运行环境
     *
     * @param id 运行环境 ID
     */
    public JavaRuntimeVO getDetail(Long id) { return JavaRuntimeAssembler.toVO(requireRuntime(id)); }

    /** 获取全部运行环境, 按创建时间倒序 */
    public List<JavaRuntimeVO> getList() {
        return runtimeMapper.selectList(Wrappers.<JavaRuntimeEntity>lambdaQuery()
                        .orderByDesc(JavaRuntimeEntity::getCreateTime, JavaRuntimeEntity::getId))
                .stream()
                .map(JavaRuntimeAssembler::toVO)
                .toList();
    }

    /**
     * 仅更新备注和更新时间, 空白备注统一清空
     *
     * @param id  运行环境 ID
     * @param dto 备注更新请求
     */
    public synchronized JavaRuntimeVO update(Long id, JavaUpdateDTO dto) {
        JavaRuntimeEntity entity = requireRuntime(id);
        String remark = dto.remark();
        if (remark != null && remark.isBlank()) remark = null;

        // 显式设置空值, 避免实体更新策略跳过需要清空的备注
        int updated = runtimeMapper.update(null, Wrappers.<JavaRuntimeEntity>lambdaUpdate()
                .eq(JavaRuntimeEntity::getId, id)
                .eq(JavaRuntimeEntity::getJavaPath, entity.getJavaPath())
                .set(JavaRuntimeEntity::getRemark, remark)
                .set(JavaRuntimeEntity::getUpdateTime, LocalDateTime.now()));
        if (updated != 1) throw new BusinessException(ResultCode.CONFLICT, "Java 运行环境信息已发生变化");

        entity.setRemark(remark);
        return JavaRuntimeAssembler.toVO(entity);
    }

    /**
     * 暂存安装目录, 数据库删除失败时恢复原目录
     *
     * @param id 运行环境 ID
     * @throws IOException 目录操作失败
     */
    public synchronized void delete(Long id) throws IOException {
        synchronized (instanceReferences) {
            JavaRuntimeEntity entity = requireRuntime(id);
            instanceReferences.requireUnusedRuntime(id);
            Path root = mineHubProperties.getDataDirectory();
            Path directory = installer.resolveDirectory(root, entity.getJavaPath(), entity.getMajorVersion());
            Path temporary = directory.resolveSibling(".delete-" + UUID.randomUUID());

            FileUtils.moveDirectory(directory, temporary);
            try {
                int removed = runtimeMapper.delete(Wrappers.<JavaRuntimeEntity>lambdaQuery()
                        .eq(JavaRuntimeEntity::getId, id)
                        .eq(JavaRuntimeEntity::getJavaPath, entity.getJavaPath()));
                if (removed != 1) throw new BusinessException(ResultCode.CONFLICT, "Java 运行环境信息已发生变化");
            } catch (RuntimeException exception) {
                FileUtils.restore(temporary, directory, exception);
                throw exception;
            }

            // 删除记录后仅清理本次暂存的目录
            try { FileUtils.deleteDirectory(temporary); }
            catch (IOException exception) { throw new IOException("Java 运行环境记录已删除, 暂存目录清理失败: " + temporary, exception); }
        }
    }

    /**
     * 获取运行环境记录并统一处理不存在的情况
     *
     * @param id 运行环境 ID
     */
    private JavaRuntimeEntity requireRuntime(Long id) {
        JavaRuntimeEntity entity = runtimeMapper.selectById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "Java 运行环境不存在");
        return entity;
    }
}
