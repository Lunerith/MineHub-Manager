package com.minehub.backend.core.application.assembler;

import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import lombok.experimental.UtilityClass;

/**
 * 负责核心对象之间的转换
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class CoreAssembler {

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
