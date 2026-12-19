package com.minehub.backend.core.application.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.utils.FileUtils;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.core.application.assembler.CoreAssembler;
import com.minehub.backend.core.infrastructure.constants.CoreConstants;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.core.infrastructure.persistence.mapper.CoreMapper;
import com.minehub.backend.core.interfaces.dto.CoreUpdateDTO;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 提供核心信息管理服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class CoreService extends ServiceImpl<CoreMapper, CoreEntity> {

    private static final Pattern INVALID_CHARACTER = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");
    private static final Pattern RESERVED_NAME = Pattern.compile("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?$");

    private final InstanceReferences instanceReferences;    // 协调实例资源引用
    private final MineHubProperties mineHubProperties;    // 项目配置

    /**
     * 获取核心详情
     *
     * @param id 核心 ID
     * @return   核心信息
     */
    public CoreVO getDetail(Long id) {
        CoreEntity entity = requireCore(id);
        return CoreAssembler.toVO(entity);
    }

    /** 获取全部核心信息, 按创建时间倒序 */
    public List<CoreVO> getList() {
        return list(Wrappers.<CoreEntity>lambdaQuery()
                .orderByDesc(CoreEntity::getCreateTime, CoreEntity::getId))
                .stream()
                .map(CoreAssembler::toVO)
                .toList();
    }

    /**
     * 删除核心记录和文件
     *
     * @param id           核心 ID
     * @throws IOException 文件操作失败
     */
    public synchronized void delete(Long id) throws IOException {
        synchronized (instanceReferences) {
            CoreEntity entity = requireCore(id);
            instanceReferences.requireUnusedCore(id);
            Path source = getFile(entity);
            Path temporaryFile = source.resolveSibling(".delete-" + UUID.randomUUID() + ".tmp");

            // 暂存核心文件, 便于数据库操作失败时恢复
            Files.move(source, temporaryFile);
            try {
                boolean removed = remove(Wrappers.<CoreEntity>lambdaQuery().eq(CoreEntity::getId, id).eq(CoreEntity::getFilePath, entity.getFilePath()));
                if (!removed) throw new BusinessException(ResultCode.CONFLICT, "核心信息已发生变化");
            } catch (RuntimeException exception) {
                FileUtils.restore(temporaryFile, source, exception);
                throw exception;
            }

            // 删除记录后清理暂存文件
            try { Files.delete(temporaryFile); }
            catch (IOException exception) { throw new IOException("核心记录已删除, 暂存文件清理失败: " + temporaryFile, exception); }
        }
    }

    /**
     * 更新核心文件名和备注
     *
     * @param id           核心 ID
     * @param dto          核心更新请求
     * @return             更新后的核心信息
     * @throws IOException 文件操作失败
     */
    public synchronized CoreVO update(Long id, CoreUpdateDTO dto) throws IOException {
        synchronized (instanceReferences) {
            String name = dto.fileName();
            validateFileName(name);

            CoreEntity entity = requireCore(id);
            Path root = mineHubProperties.getDataDirectory();
            Path source = getFile(entity);
            Path target = source.resolveSibling(name);
            boolean renamed = !name.equals(entity.getFileName());
            if (renamed) {
                instanceReferences.requireUnusedCore(id);
                try { Files.move(source, target); }
                catch (FileAlreadyExistsException exception) { throw new BusinessException(ResultCode.CONFLICT, "目标核心文件已存在"); }
            }

            try {
                LocalDateTime now = LocalDateTime.now();
                String filePath = root.relativize(target).toString();
                boolean updated = update(Wrappers.<CoreEntity>lambdaUpdate()
                        .eq(CoreEntity::getId, id)
                        .eq(CoreEntity::getFilePath, entity.getFilePath())
                        .set(CoreEntity::getFileName, name)
                        .set(CoreEntity::getFilePath, filePath)
                        .set(CoreEntity::getRemark, dto.remark())
                        .set(CoreEntity::getUpdateTime, now));
                if (!updated) throw new BusinessException(ResultCode.CONFLICT, "核心信息已发生变化");
                entity.setFileName(name);
                entity.setFilePath(filePath);
                entity.setRemark(dto.remark());
                entity.setUpdateTime(now);
            } catch (RuntimeException exception) {
                if (renamed) FileUtils.restore(target, source, exception);
                throw exception;
            }
            return CoreAssembler.toVO(entity);
        }
    }

    /**
     * 获取核心记录并统一处理记录不存在的情况
     *
     * @param id 核心 ID
     * @return   核心记录
     */
    public CoreEntity requireCore(Long id) {
        CoreEntity entity = getById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "核心不存在");
        return entity;
    }

    /**
     * 校验跨平台核心文件名
     *
     * @param name 核心文件名
     */
    private void validateFileName(String name) {
        if (name == null || name.length() > CoreConstants.FILE_NAME_MAX_LENGTH
                || !name.toLowerCase(Locale.ROOT).endsWith(CoreConstants.JAR_EXTENSION)
                || INVALID_CHARACTER.matcher(name).find() || RESERVED_NAME.matcher(name).matches()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "核心文件名无效");
        }
    }

    /**
     * 校验并获取核心文件路径
     *
     * @param entity       核心记录
     * @return             核心文件路径
     * @throws IOException 文件路径解析失败
     */
    public Path getFile(CoreEntity entity) throws IOException {
        Path root = mineHubProperties.getDataDirectory();
        Path cores = root.resolve(CoreConstants.DIRECTORY);
        Path relative = Path.of(entity.getFilePath());
        Path source = root.resolve(relative).normalize();
        if (relative.isAbsolute() || !source.startsWith(cores) || !source.getFileName().toString().equals(entity.getFileName())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "核心文件路径无效");
        }
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
                || !PathUtils.contains(root, cores)
                || !PathUtils.contains(cores, source)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "核心文件不存在或路径无效");
        }
        return source;
    }
}
