package com.minehub.backend.core.application.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.application.assembler.CoreAssembler;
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
import java.util.Locale;
import java.util.UUID;

/**
 * 提供核心信息管理服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class CoreService extends ServiceImpl<CoreMapper, CoreEntity> {

    private final MineHubProperties mineHubProperties;    // 项目配置

    /**
     * 获取核心详情
     *
     * @param id 核心 ID
     * @return   核心信息
     */
    public CoreVO getDetail(Long id) {
        CoreEntity entity = getById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "核心不存在");
        return CoreAssembler.toVO(entity);
    }

    /**
     * 删除核心记录和文件
     *
     * @param id           核心 ID
     * @throws IOException 文件操作失败
     */
    public synchronized void delete(Long id) throws IOException {
        CoreEntity entity = getById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "核心不存在");
        Path source = getFile(entity);
        Path temporaryFile = source.resolveSibling(".delete-" + UUID.randomUUID() + ".tmp");

        // 暂存核心文件, 便于数据库操作失败时恢复
        Files.move(source, temporaryFile);
        try {
            boolean removed = remove(Wrappers.<CoreEntity>lambdaQuery().eq(CoreEntity::getId, id).eq(CoreEntity::getFilePath, entity.getFilePath()));
            if (!removed) throw new BusinessException(ResultCode.CONFLICT, "核心信息已发生变化");
        } catch (RuntimeException exception) {
            try { Files.move(temporaryFile, source); }
            catch (IOException restoreException) { exception.addSuppressed(restoreException); }
            throw exception;
        }

        // 删除记录后清理暂存文件
        try { Files.delete(temporaryFile); }
        catch (IOException exception) { throw new IOException("核心记录已删除, 暂存文件清理失败: " + temporaryFile, exception); }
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
        String name = dto.fileName();
        if (name == null || name.isBlank() || name.length() > 255
                || !name.toLowerCase(Locale.ROOT).endsWith(".jar")
                || name.matches(".*[\\\\/:*?\"<>|\\p{Cntrl}].*")
                || name.endsWith(" ") || name.endsWith(".")
                || name.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?$")) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "核心文件名无效");
        }

        CoreEntity entity = getById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "核心不存在");
        Path root = mineHubProperties.getDataDirectory();
        Path source = getFile(entity);
        Path target = source.resolveSibling(name);
        boolean renamed = !name.equals(entity.getFileName());
        if (renamed) {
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
            if (renamed) {
                try { Files.move(target, source); }
                catch (IOException restoreException) { exception.addSuppressed(restoreException); }
            }
            throw exception;
        }
        return CoreAssembler.toVO(entity);
    }

    /**
     * 校验并获取核心文件路径
     *
     * @param entity       核心记录
     * @return             核心文件路径
     * @throws IOException 文件路径解析失败
     */
    private Path getFile(CoreEntity entity) throws IOException {
        Path root = mineHubProperties.getDataDirectory();
        Path cores = root.resolve("cores").normalize();
        Path relative = Path.of(entity.getFilePath());
        Path source = root.resolve(relative).normalize();
        if (relative.isAbsolute() || !source.startsWith(cores) || !source.getFileName().toString().equals(entity.getFileName())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "核心文件路径无效");
        }
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
                || !cores.toRealPath().startsWith(root.toRealPath())
                || !source.toRealPath().startsWith(cores.toRealPath())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "核心文件不存在或路径无效");
        }
        return source;
    }
}
