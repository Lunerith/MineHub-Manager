package com.minehub.backend.core.application.assembler;

import com.minehub.backend.core.infrastructure.constants.CoreConstants;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import lombok.experimental.UtilityClass;

import java.nio.file.Path;

/**
 * 负责核心对象之间的转换
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class CoreAssembler {

    /**
     * 将下载结果转换为本地核心记录
     *
     * @param version     Paper 版本
     * @param buildNumber 构建编号
     * @param file        数据目录下的相对路径
     * @param size        文件字节数
     * @param sha256      文件哈希
     */
    public CoreEntity toPaperEntity(String version, int buildNumber, Path file, long size, String sha256) {
        return CoreEntity.builder()
                .coreType(CoreConstants.PAPER)
                .version(version)
                .buildNumber(buildNumber)
                .fileName(file.getFileName().toString())
                .fileSize(size)
                .filePath(file.toString())
                .sha256(sha256)
                .build();
    }

    /**
     * 将核心实体转换为响应数据
     *
     * @param entity 核心实体
     * @return       核心响应数据
     */
    public CoreVO toVO(CoreEntity entity) {
        return CoreVO.builder()
                .id(entity.getId())
                .coreType(entity.getCoreType())
                .version(entity.getVersion())
                .buildNumber(entity.getBuildNumber())
                .fileName(entity.getFileName())
                .fileSize(entity.getFileSize())
                .remark(entity.getRemark())
                .createTime(entity.getCreateTime())
                .build();
    }
}
