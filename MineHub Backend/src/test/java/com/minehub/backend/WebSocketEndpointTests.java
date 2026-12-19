package com.minehub.backend;

import com.minehub.backend.common.application.service.MessageService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 STOMP 连接的登录校验和消息推送
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:sqlite:file:websocket-test?mode=memory&cache=shared",
        "minehub.security.password.iterations=1000"
})
class WebSocketEndpointTests {

    @Autowired
    private MessageService messageService;

    @Autowired
    private ObjectMapper mapper;

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final WebSocketStompClient stompClient = new WebSocketStompClient(new StandardWebSocketClient());

    /** 验证未登录连接被拒绝, 登录后可订阅主题和用户队列 */
    @Test
    void authenticatesAndPushesMessages() throws Exception {
        stompClient.setMessageConverter(new JacksonJsonMessageConverter());
        assertThrows(ExecutionException.class, () -> connect(null));
        assertThrows(ExecutionException.class, () -> connect("invalid-token"));

        JsonNode setup = post("/setup", "{\"username\":\"admin\",\"password\":\"password1\"}", null);
        assertEquals(200, setup.path("code").intValue());
        JsonNode login = post("/auth/login", "{\"username\":\"admin\",\"password\":\"password1\"}", null);
        assertEquals(200, login.path("code").intValue());
        String token = login.at("/data/token").asString();
        long userId = login.at("/data/user/id").longValue();

        StompSession session = connect(token);
        try {
            BlockingQueue<JsonNode> topics = subscribe(session, "/topic/test");
            BlockingQueue<JsonNode> queues = subscribe(session, "/user/queue/test");

            // 简单代理发送订阅回执不稳定, 等待订阅帧处理完成
            Thread.sleep(300);
            messageService.sendToTopic("test", "topic-event", Map.of("value", 1));
            messageService.sendToUser(userId, "test", "user-event", Map.of("value", 2));

            JsonNode topic = await(topics);
            assertEquals("topic-event", topic.path("type").asString());
            assertEquals(1, topic.at("/data/value").intValue());
            assertTrue(topic.path("timestamp").longValue() > 0);

            JsonNode queue = await(queues);
            assertEquals("user-event", queue.path("type").asString());
            assertEquals(2, queue.at("/data/value").intValue());

            assertEquals(200, post("/auth/logout", "{}", token).path("code").intValue());
            messageService.sendToTopic("test", "after-logout", Map.of("value", 3));
            assertNull(topics.poll(1, TimeUnit.SECONDS));
        } finally {
            session.disconnect();
        }
    }

    /**
     * 携带令牌建立 STOMP 连接
     *
     * @param token 登录令牌
     */
    private StompSession connect(String token) throws Exception {
        StompHeaders headers = new StompHeaders();
        if (token != null) headers.add("Authorization", token);
        return stompClient.connectAsync("ws://127.0.0.1:" + port + "/api/ws",
                        new WebSocketHttpHeaders(), headers, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    /**
     * 订阅目标并返回接收到的消息队列
     *
     * @param session     已连接的会话
     * @param destination 订阅目标
     */
    private BlockingQueue<JsonNode> subscribe(StompSession session, String destination) {
        BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {

            /**
             * 指定按 JSON 节点接收消息
             *
             * @param headers 帧头
             */
            @Override
            public Type getPayloadType(StompHeaders headers) { return JsonNode.class; }

            /**
             * 将收到的消息放入队列
             *
             * @param headers 帧头
             * @param payload 消息内容
             */
            @Override
            public void handleFrame(StompHeaders headers, Object payload) { messages.add((JsonNode) payload); }
        });
        return messages;
    }

    /**
     * 等待一条推送消息
     *
     * @param messages 消息队列
     */
    private JsonNode await(BlockingQueue<JsonNode> messages) throws InterruptedException {
        JsonNode message = messages.poll(5, TimeUnit.SECONDS);
        assertNotNull(message, "未收到推送消息");
        return message;
    }

    /**
     * 发送 JSON 请求
     *
     * @param path  接口路径
     * @param body  请求体
     * @param token 登录令牌
     */
    private JsonNode post(String path, String body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) builder.header("Authorization", token);
        return mapper.readTree(http.send(builder.build(), HttpResponse.BodyHandlers.ofString()).body());
    }
}
