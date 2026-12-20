package com.minehub.backend.instance.infrastructure.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 定义服务器实例的运行状态
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@RequiredArgsConstructor
public enum InstanceState {

    STOPPED("stopped"),
    STARTING("starting"),
    RUNNING("running"),
    STOPPING("stopping"),
    ERROR("error"),
    CONNECTION_ERROR("connection_error"),
    IDENTITY_UNCONFIRMED("identity_unconfirmed");

    private final String code;

    /**
     * 判断当前状态是否允许流转到目标状态
     *
     * @param target 目标状态
     */
    public boolean canTransitionTo(InstanceState target) {
        return switch (this) {
            case STOPPED -> target == STARTING;
            case STARTING -> target == RUNNING || target == STOPPED || target == ERROR || target == CONNECTION_ERROR;
            case RUNNING -> target == STOPPING || target == ERROR || target == CONNECTION_ERROR;
            case STOPPING -> target == STOPPED || target == ERROR || target == CONNECTION_ERROR;
            case ERROR -> target == STARTING || target == STOPPED;
            case CONNECTION_ERROR -> target == STOPPED || target == ERROR;
            case IDENTITY_UNCONFIRMED -> target == STOPPED;
        };
    }

    /**
     * 按状态编码查找, 未定义的编码返回 null
     *
     * @param code 状态编码
     */
    public static InstanceState fromCode(String code) {
        for (InstanceState item : values()) {
            if (item.code.equals(code)) return item;
        }
        return null;
    }
}
