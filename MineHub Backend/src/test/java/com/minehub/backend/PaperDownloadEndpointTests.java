package com.minehub.backend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        String setup = post(client, "/setup", "{\"username\":\"testadmin\",\"password\":\"password1\"}", null);
        assertTrue(setup.contains("\"code\":200"), setup);
        String login = post(client, "/auth/login", "{\"username\":\"testadmin\",\"password\":\"password1\"}", null);
        Matcher token = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"").matcher(login);
        assertTrue(token.find(), login);
        String response = post(client, "/core/paper/downloads", "{\"version\":\"1.21.4\"}", token.group(1));
        assertTrue(response.contains("\"code\":200"), response);
        Matcher fileName = Pattern.compile("\"fileName\"\\s*:\\s*\"(paper-1\\.21\\.4-\\d+\\.jar)\"").matcher(response);
        assertTrue(fileName.find(), response);
        Path file = dataDirectory.resolve("cores").resolve("paper").resolve(fileName.group(1));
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
    private String post(HttpClient client, String path, String body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", token);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString()).body();
    }
}
