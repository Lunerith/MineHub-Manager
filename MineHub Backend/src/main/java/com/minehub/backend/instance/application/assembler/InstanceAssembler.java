package com.minehub.backend.instance.application.assembler;

import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.interfaces.vo.InstanceVO;
import lombok.experimental.UtilityClass;

/**
 * 负责实例对象之间的转换
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class InstanceAssembler {

    /**
     * 将实例实体转换为响应数据
     *
     * @param entity 实例实体
     * @return       实例响应数据
     */
    public InstanceVO toVO(InstanceEntity entity) {
        return InstanceVO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .coreId(entity.getCoreId())
                .javaId(entity.getJavaId())
                .port(entity.getPort())
                .remark(entity.getRemark())
                .createTime(entity.getCreateTime())
                .build();
    }
}
