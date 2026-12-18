package com.minehub.backend;

import com.minehub.backend.java.infrastructure.client.AdoptiumClient;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.interfaces.vo.AdoptiumAssetVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumBinaryVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumVersionVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 通过登录后的 HTTP 请求验证 Java 运行环境管理和文件回滚
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:sqlite:file:java-endpoint-test?mode=memory&cache=shared",
        "minehub.security.password.iterations=1000"
})
class JavaRuntimeEndpointTests {

    @MockitoSpyBean
    private AdoptiumClient adoptiumClient;

    @MockitoSpyBean
    private JavaRuntimeInstaller installer;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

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

    /** 默认只替换外部查询和安装, 保留真实数据库和目录删除逻辑 */
    private void prepareLocalRuntime() throws IOException {
        var binary = new AdoptiumBinaryVO("windows", "x64", "jre", "hotspot", null);
        var asset = new AdoptiumAssetVO(binary, new AdoptiumVersionVO(21, "21.0.1"));
        doReturn(asset).when(adoptiumClient).getAsset(eq(21), anyString(), anyString());
        doAnswer(call -> {
            Path directory = call.getArgument(1);
            Path bin = Files.createDirectories(directory.resolve("jdk/bin"));
            return Files.writeString(bin.resolve("java.exe"), "test");
        }).when(installer).install(eq(binary), any(Path.class));
    }

    /** 验证所有接口均需登录 */
    @Test
    void requiresLogin() throws Exception {
        request("GET", "/java", null, 401);
        request("POST", "/java/downloads", "{\"majorVersion\":21}", 401);
        request("GET", "/java/1", null, 401);
        request("PATCH", "/java/1", "{\"remark\":null}", 401);
        request("DELETE", "/java/1", null, 401);
    }

    /** 验证安装, 详情, 备注修改及清空, 删除和重复访问 */
    @Test
    void managesRuntime() throws Exception {
        if (!Boolean.getBoolean("java.live")) prepareLocalRuntime();
        String credentials = "{\"username\":\"admin\",\"password\":\"password1\"}";
        request("POST", "/setup", credentials, 200);
        token = request("POST", "/auth/login", credentials, 200).path("token").asString();

        request("POST", "/java/downloads", "{}", 400);
        request("POST", "/java/downloads", "{\"majorVersion\":7}", 400);
        request("POST", "/java/downloads", "{\"majorVersion\":100}", 400);
        JsonNode installed = request("POST", "/java/downloads", "{\"majorVersion\":21}", 200);
        assertEquals(21, installed.path("majorVersion").intValue());
        long id = installed.path("id").longValue();
        String url = "/java/" + id;
        Path relative = Path.of(installed.path("javaPath").asString());
        assertTrue(relative.startsWith("runtimes"));
        Path directory = dataDirectory.resolve(relative.subpath(0, 2));
        Path executable = dataDirectory.resolve(relative);
        assertTrue(Files.isRegularFile(executable));
        assertEquals(installed, request("GET", url, null, 200));
        JsonNode runtimes = request("GET", "/java", null, 200);
        assertEquals(1, runtimes.size());
        assertEquals(installed, runtimes.path(0));

        String update = "{\"remark\":\"主服\",\"javaPath\":\"other\",\"majorVersion\":17}";
        assertEquals("主服", request("PATCH", url, update, 200).path("remark").asString());
        request("PATCH", url, "{}", 400);
        request("PATCH", url, "{\"remark\":\"" + "a".repeat(501) + "\"}", 400);
        JsonNode detail = request("GET", url, null, 200);
        assertEquals("主服", detail.path("remark").asString());
        assertEquals(installed.path("javaPath"), detail.path("javaPath"));
        assertEquals(21, detail.path("majorVersion").intValue());

        request("PATCH", url, "{\"remark\":null}", 200);
        assertTrue(request("GET", url, null, 200).path("remark").isNull());
        request("PATCH", url, update, 200);
        request("PATCH", url, "{\"remark\":\"  \"}", 200);
        assertTrue(request("GET", url, null, 200).path("remark").isNull());

        // 在暂存目录之后模拟数据库拒绝删除
        jdbc.execute("CREATE TRIGGER reject_delete BEFORE DELETE ON MC_JAVA BEGIN SELECT RAISE(IGNORE); END");
        try { request("DELETE", url, null, 409); }
        finally { jdbc.execute("DROP TRIGGER reject_delete"); }
        assertTrue(Files.isRegularFile(executable));
        request("GET", url, null, 200);

        Path keep = Files.createDirectory(dataDirectory.resolve("runtimes/other"));
        request("DELETE", url, null, 200);
        assertFalse(Files.exists(directory));
        assertTrue(Files.isDirectory(keep));
        try (var children = Files.list(keep.getParent())) { assertEquals(java.util.List.of(keep), children.toList()); }
        request("GET", url, null, 404);
        request("PATCH", url, update, 404);
        request("DELETE", url, null, 404);
        assertEquals(0, request("GET", "/java", null, 200).size());
    }

    /**
     * 发送请求并校验业务码, 避免输出登录响应
     *
     * @param method 请求方法
     * @param path   接口路径
     * @param body   请求体
     * @param code   预期业务码
     */
    private JsonNode request(String method, String path, String body, int code) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path));
        if (token != null) builder.header("Authorization", token);
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        JsonNode response = mapper.readTree(client.send(builder.build(), HttpResponse.BodyHandlers.ofString()).body());
        assertEquals(code, response.path("code").intValue(), method + " " + path + " " + response.path("message"));
        return response.path("data");
    }
}
