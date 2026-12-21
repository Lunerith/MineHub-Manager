package com.minehub.backend.instance.application.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.instance.infrastructure.utils.InstanceSettings;
import com.minehub.backend.instance.interfaces.dto.EulaUpdateDTO;
import com.minehub.backend.instance.interfaces.dto.PropertiesUpdateDTO;
import com.minehub.backend.instance.interfaces.vo.InstanceConfigVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 管理实例的 EULA 和服务端配置
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class InstanceConfigService {

    private static final Pattern KEY_PATTERN = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final InstanceOperationLocks operationLocks;  // 协调实例操作
    private final InstanceMapper instanceMapper;          // 实例数据访问
    private final InstanceConfigFiles configFiles;        // 配置文件读写
    private final MineHubProperties mineHubProperties;    // 项目配置

    /**
     * 读取实例配置, 缺少配置文件时按当前实例信息生成
     *
     * @param id           实例 ID
     * @return             EULA 状态和配置键值
     * @throws IOException 文件读写失败
     */
    public InstanceConfigVO getConfig(Long id) throws IOException {
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            InstanceEntity instance = requireInstance(id);
            Path directory = configFiles.resolveDirectory(mineHubProperties.getDataDirectory(), id);
            configFiles.initializeIfAbsent(directory, instance);
            return read(directory);
        }
    }

    /**
     * 更新 EULA 同意状态
     *
     * @param id           实例 ID
     * @param dto          EULA 更新请求
     * @return             更新后的实例配置
     * @throws IOException 文件读写失败
     */
    public InstanceConfigVO updateEula(Long id, EulaUpdateDTO dto) throws IOException {
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            InstanceEntity instance = requireInstance(id);
            Path directory = configFiles.resolveDirectory(mineHubProperties.getDataDirectory(), id);
            configFiles.initializeIfAbsent(directory, instance);
            configFiles.writeEula(directory, dto.eula());
            return read(directory);
        }
    }

    /**
     * 合并更新服务端配置并同步实例受管字段
     *
     * @param id           实例 ID
     * @param dto          配置合并请求
     * @return             更新后的实例配置
     * @throws IOException 文件读写失败
     */
    public InstanceConfigVO updateProperties(Long id, PropertiesUpdateDTO dto) throws IOException {
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            InstanceEntity instance = requireInstance(id);
            Path directory = configFiles.resolveDirectory(mineHubProperties.getDataDirectory(), id);
            configFiles.initializeIfAbsent(directory, instance);

            Map<String, String> properties = new TreeMap<>(configFiles.readProperties(directory));
            InstanceSettings.toProperties(instance).forEach(properties::putIfAbsent);

            for (Map.Entry<String, String> entry : dto.properties().entrySet()) {
                String key = entry.getKey();
                if (key == null || !KEY_PATTERN.matcher(key).matches()) {
                    throw new BusinessException(ResultCode.BAD_REQUEST, "配置键无效");
                }

                String value = entry.getValue();
                if (value == null || value.isEmpty()) {
                    if (InstanceConstants.SERVER_PORT_KEY.equals(key)) {
                        throw new BusinessException(ResultCode.BAD_REQUEST, "server-port 不能删除");
                    }
                    properties.remove(key);
                } else {
                    properties.put(key, value);
                }
            }

            InstanceEntity updatedInstance = instance.toBuilder().build();
            InstanceSettings.applyProperties(updatedInstance, properties);
            byte[] snapshot = configFiles.readPropertiesBytes(directory);
            try {
                configFiles.writeProperties(directory, properties);
                if (!InstanceSettings.toProperties(instance).equals(InstanceSettings.toProperties(updatedInstance))) {
                    int updated = instanceMapper.update(null, Wrappers.<InstanceEntity>lambdaUpdate()
                            .eq(InstanceEntity::getId, id)
                            .eq(InstanceEntity::getPort, instance.getPort())
                            .set(InstanceEntity::getPort, updatedInstance.getPort())
                            .set(InstanceEntity::getGameMode, updatedInstance.getGameMode())
                            .set(InstanceEntity::getDifficulty, updatedInstance.getDifficulty())
                            .set(InstanceEntity::getWhiteList, updatedInstance.getWhiteList())
                            .set(InstanceEntity::getOnlineMode, updatedInstance.getOnlineMode())
                            .set(InstanceEntity::getMaxPlayers, updatedInstance.getMaxPlayers())
                            .set(InstanceEntity::getUpdateTime, LocalDateTime.now()));
                    if (updated != 1) throw new BusinessException(ResultCode.CONFLICT, "实例信息已发生变化");
                }
            } catch (IOException | RuntimeException exception) {
                configFiles.restoreProperties(directory, snapshot, exception);
                throw exception;
            }
            return read(directory);
        }
    }

    /**
     * 读取实例目录中的配置文件
     *
     * @param directory 实例目录
     */
    private InstanceConfigVO read(Path directory) throws IOException {
        return new InstanceConfigVO(configFiles.readEula(directory), configFiles.readProperties(directory));
    }

    /**
     * 获取实例记录并统一处理不存在的情况
     *
     * @param id 实例 ID
     */
    private InstanceEntity requireInstance(Long id) {
        InstanceEntity entity = instanceMapper.selectById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "实例不存在");
        return entity;
    }
}
