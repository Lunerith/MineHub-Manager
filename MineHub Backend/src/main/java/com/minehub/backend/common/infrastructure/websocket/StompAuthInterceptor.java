package com.minehub.backend.common.infrastructure.websocket;

import cn.dev33.satoken.stp.StpUtil;
import org.jspecify.annotations.NonNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 校验 STOMP 连接携带的登录令牌
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
public class StompAuthInterceptor implements ChannelInterceptor {

    /** 会话属性中的登录用户 ID 键 */
    public static final String LOGIN_ID_ATTRIBUTE = "loginId";
    private static final String AUTHORIZATION_HEADER = "Authorization";  // 与 Sa-Token 的 token-name 配置一致

    /**
     * 校验连接与后续消息帧的登录状态
     *
     * @param message 消息
     * @param channel 消息通道
     * @return        原始消息
     */
    @Override
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) return message;

        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            String token = accessor.getFirstNativeHeader(AUTHORIZATION_HEADER);
            Object loginId = token == null || token.isBlank() ? null : StpUtil.getLoginIdByToken(token);
            if (loginId == null) throw new MessagingException("未登录或登录已失效");

            // 绑定用户后 /user 目标才能按用户路由
            accessor.setUser(loginId::toString);
            Map<String, Object> attributes = accessor.getSessionAttributes();
            if (attributes != null) attributes.put(LOGIN_ID_ATTRIBUTE, loginId);
        }
        return message;
    }
}
