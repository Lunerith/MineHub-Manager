package com.minehub.backend.instance.infrastructure.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import com.minehub.backend.common.application.port.MaintenanceGuard;

/**
 * 校验实例对核心和 Java 运行环境的引用
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class InstanceReferences {

    private final InstanceMapper instanceMapper;  // 实例数据访问

    @Autowired
    private ObjectProvider<MaintenanceGuard> maintenanceGuards;

    /**
     * 拒绝变更被实例引用的核心文件
     *
     * @param coreId 核心 ID
     */
    public void requireUnusedCore(Long coreId) {
        if (maintenanceGuards != null) maintenanceGuards.orderedStream().forEach(guard -> guard.requireCoreUnused(coreId));
        if (instanceMapper.exists(Wrappers.<InstanceEntity>lambdaQuery().eq(InstanceEntity::getCoreId, coreId))) {
            throw new BusinessException(ResultCode.CONFLICT, "核心已被实例使用");
        }
    }

    /**
     * 拒绝删除被实例引用的 Java 运行环境
     *
     * @param javaId 运行环境 ID
     */
    public void requireUnusedRuntime(Long javaId) {
        if (maintenanceGuards != null) maintenanceGuards.orderedStream().forEach(guard -> guard.requireRuntimeUnused(javaId));
        if (instanceMapper.exists(Wrappers.<InstanceEntity>lambdaQuery().eq(InstanceEntity::getJavaId, javaId))) {
            throw new BusinessException(ResultCode.CONFLICT, "Java 运行环境已被实例使用");
        }
    }
}
