package com.minehub.backend.common.interfaces.messages;

/**
 * 定义 WebSocket 推送消息
 *
 * @param type      消息类型
 * @param data      消息数据
 * @param timestamp 推送时间, 毫秒时间戳
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record PushMessage(String type, Object data, long timestamp) {

    /**
     * 使用当前时间创建推送消息
     *
     * @param type 消息类型
     * @param data 消息数据
     */
    public static PushMessage of(String type, Object data) {
        return new PushMessage(type, data, System.currentTimeMillis());
    }
}
