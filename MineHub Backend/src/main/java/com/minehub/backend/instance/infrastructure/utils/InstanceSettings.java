package com.minehub.backend.instance.infrastructure.utils;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import lombok.experimental.UtilityClass;

import java.util.Map;

/**
 * 转换并校验实例管理的服务端配置
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class InstanceSettings {

    /**
     * 将实例配置转换为服务端属性
     *
     * @param instance 实例信息
     */
    public Map<String, String> toProperties(InstanceEntity instance) {
        validate(instance);
        return Map.of("server-port", instance.getPort().toString(),
                "gamemode", instance.getGameMode(), "difficulty", instance.getDifficulty(),
                "white-list", instance.getWhiteList().toString(), "online-mode", instance.getOnlineMode().toString(),
                "max-players", instance.getMaxPlayers().toString());
    }

    /**
     * 从服务端属性同步实例字段, 缺失的受管属性拒绝保存
     *
     * @param instance   实例信息
     * @param properties 服务端属性
     */
    public void applyProperties(InstanceEntity instance, Map<String, String> properties) {
        instance.setPort(integer(properties, "server-port"));
        instance.setGameMode(properties.get("gamemode"));
        instance.setDifficulty(properties.get("difficulty"));
        instance.setWhiteList(bool(properties, "white-list"));
        instance.setOnlineMode(bool(properties, "online-mode"));
        instance.setMaxPlayers(integer(properties, "max-players"));
        validate(instance);
    }

    /**
     * 校验服务端配置与内存范围
     *
     * @param instance 实例信息
     */
    public void validate(InstanceEntity instance) {
        if (instance.getGameMode() == null || !instance.getGameMode().matches("survival|creative|adventure|spectator")) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "游戏模式无效");
        }
        if (instance.getDifficulty() == null || !instance.getDifficulty().matches("peaceful|easy|normal|hard")) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "游戏难度无效");
        }
        if (instance.getPort() == null || instance.getPort() < 1 || instance.getPort() > 65535
                || instance.getMaxPlayers() == null || instance.getMaxPlayers() < 1
                || instance.getWhiteList() == null || instance.getOnlineMode() == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "实例服务端配置无效");
        }
        if (instance.getInitialMemory() == null || instance.getMaxMemory() == null
                || instance.getInitialMemory() < 1 || instance.getMaxMemory() < instance.getInitialMemory()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "初始内存必须大于零且不能超过最大内存");
        }
    }

    /**
     * 解析正整数属性
     *
     * @param properties 服务端属性
     * @param key        属性名
     */
    private int integer(Map<String, String> properties, String key) {
        try { return Integer.parseInt(properties.get(key).trim()); }
        catch (NullPointerException | NumberFormatException exception) {
            throw new BusinessException(ResultCode.BAD_REQUEST, key + " 无效");
        }
    }

    /**
     * 解析布尔属性
     *
     * @param properties 服务端属性
     * @param key        属性名
     */
    private boolean bool(Map<String, String> properties, String key) {
        String value = properties.get(key);
        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, key + " 无效");
        }
        return Boolean.parseBoolean(value);
    }
}
