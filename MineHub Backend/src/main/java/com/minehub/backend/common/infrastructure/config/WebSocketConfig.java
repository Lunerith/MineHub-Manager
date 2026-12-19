package com.minehub.backend.common.infrastructure.config;

import com.minehub.backend.common.infrastructure.properties.CorsProperties;
import com.minehub.backend.common.infrastructure.websocket.StompAuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * 配置 STOMP over WebSocket 的端点, 代理和登录校验
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final CorsProperties corsProperties;          // 跨域配置
    private final StompAuthInterceptor authInterceptor;   // 连接鉴权
    private final JsonMapper jsonMapper;                  // 消息序列化

    /**
     * 复用 Spring 已配置的 JSON 映射
     *
     * @param corsProperties  跨域配置
     * @param authInterceptor 连接鉴权
     * @param objectMapper    Spring 配置的 JSON 映射
     */
    public WebSocketConfig(CorsProperties corsProperties, StompAuthInterceptor authInterceptor, ObjectMapper objectMapper) {
        this.corsProperties = corsProperties;
        this.authInterceptor = authInterceptor;
        this.jsonMapper = objectMapper instanceof JsonMapper mapper ? mapper : JsonMapper.builder().build();
    }

    /**
     * 注册 STOMP 连接端点
     *
     * @param registry 端点注册器
     */
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOrigins(corsProperties.allowedOrigin());
    }

    /**
     * 配置简单代理和应用目标前缀
     *
     * @param registry 代理注册器
     */
    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    /**
     * 注册入站消息的登录校验
     *
     * @param registration 通道注册
     */
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor);
    }

    /**
     * 在推送时检查会话令牌是否仍有效
     *
     * @param registration 通道注册
     */
    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor.outbound());
    }

    /**
     * 使用与接口一致的 JSON 映射转换消息
     *
     * @param converters 消息转换器
     * @return           是否继续添加默认转换器
     */
    @Override
    public boolean configureMessageConverters(List<MessageConverter> converters) {
        converters.add(new JacksonJsonMessageConverter(jsonMapper));
        return true;
    }
}
