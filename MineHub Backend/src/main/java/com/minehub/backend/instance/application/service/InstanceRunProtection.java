package com.minehub.backend.instance.application.service;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 在启动和删除前检查实例运行标记
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class InstanceRunProtection {

    private final InstanceRunFiles runFiles;
    private final MineHubProperties properties;

    /**
     * 有运行标记或无法确认标记时拒绝操作
     *
     * @param instanceId 实例 ID
     */
    public void requireInactive(Long instanceId) {
        try {
            if (runFiles.readActive(properties.getDataDirectory(), instanceId).isPresent()) {
                throw new BusinessException(ResultCode.CONFLICT, "实例存在运行记录, 无法执行该操作");
            }
        } catch (IOException | SecurityException exception) {
            throw new BusinessException(ResultCode.CONFLICT, "无法确认实例运行状态");
        }
    }
}
