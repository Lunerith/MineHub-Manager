package com.minehub.backend.common.application.service;

import com.minehub.backend.common.interfaces.messages.PushMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/**
 * 提供 WebSocket 消息推送
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class MessageService {

    private static final String TOPIC_PREFIX = "/topic/";
    private static final String QUEUE_PREFIX = "/queue/";

    private final SimpMessagingTemplate messagingTemplate;  // STOMP 消息模板

    /**
     * 向主题广播消息
     *
     * @param topic 主题名称, 不含 /topic 前缀
     * @param type  消息类型
     * @param data  消息数据
     */
    public void sendToTopic(String topic, String type, Object data) {
        messagingTemplate.convertAndSend(destination(TOPIC_PREFIX, topic), PushMessage.of(type, data));
    }

    /**
     * 向指定用户推送消息
     *
     * @param userId 用户 ID
     * @param queue  队列名称, 不含 /queue 前缀
     * @param type   消息类型
     * @param data   消息数据
     */
    public void sendToUser(Long userId, String queue, String type, Object data) {
        messagingTemplate.convertAndSendToUser(userId.toString(), destination(QUEUE_PREFIX, queue), PushMessage.of(type, data));
    }

    /**
     * 拼接完整的目标地址
     *
     * @param prefix 目标前缀
     * @param name   主题或队列名称
     */
    private String destination(String prefix, String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("消息目标不能为空");
        return prefix + name;
    }
}
