package com.minehub.backend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 Paper 核心下载接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:sqlite:file:paper-endpoint-test?mode=memory&cache=shared",
        "minehub.security.password.iterations=1000"
})
@EnabledIfSystemProperty(named = "paper.live", matches = "true")
class PaperDownloadEndpointTests {

    @TempDir
    static Path dataDirectory;

    @Autowired
    private ObjectMapper mapper;

    @LocalServerPort
    int port;

    /**
     * 配置隔离的运行数据目录
     *
     * @param registry 动态配置注册器
     */
    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("minehub.data-directory", () -> dataDirectory.toString());
    }

    /** 验证登录后通过接口下载真实 Paper 核心 */
    @Test
    void downloadsPaperThroughAuthenticatedEndpoint() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        JsonNode setup = post(client, "/setup", "{\"username\":\"testadmin\",\"password\":\"password1\"}", null);
        assertEquals(200, setup.path("code").intValue());
        JsonNode login = post(client, "/auth/login", "{\"username\":\"testadmin\",\"password\":\"password1\"}", null);
        assertEquals(200, login.path("code").intValue());
        String token = login.at("/data/token").asString();
        JsonNode response = post(client, "/core/paper/downloads", "{\"version\":\"1.21.4\"}", token);
        assertEquals(200, response.path("code").intValue());
        String fileName = response.at("/data/fileName").asString();
        assertTrue(fileName.matches("paper-1\\.21\\.4-\\d+\\.jar"));
        Path file = dataDirectory.resolve("cores").resolve("paper").resolve(fileName);
        assertTrue(Files.isRegularFile(file));
        assertTrue(Files.size(file) > 0);
    }

    /**
     * 发送 JSON 请求
     *
     * @param client HTTP 客户端
     * @param path   请求路径
     * @param body   请求内容
     * @param token  登录令牌
     * @return       响应内容
     */
    private JsonNode post(HttpClient client, String path, String body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", token);
        return mapper.readTree(client.send(request.build(), HttpResponse.BodyHandlers.ofString()).body());
    }
}
