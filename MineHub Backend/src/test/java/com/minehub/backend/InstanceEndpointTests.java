package com.minehub.backend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过登录后的 HTTP 请求验证实例管理和核心文件复制
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:sqlite:file:instance-endpoint-test?mode=memory&cache=shared",
        "minehub.security.password.iterations=1000"
})
class InstanceEndpointTests {

    private static final String CORE_FILE = "paper-1.21.4-1.jar";

    @TempDir
    static Path dataDirectory;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper mapper;

    @LocalServerPort
    int port;

    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

    /**
     * 配置隔离的运行数据目录
     *
     * @param registry 动态配置注册器
     */
    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("minehub.data-directory", () -> dataDirectory.toString());
    }

    /** 验证实例创建, 列表, 详情, 修改, 删除以及核心文件复制 */
    @Test
    void managesInstances() throws Exception {
        request("GET", "/instance", null, 401);
        request("GET", "/instance/1/config", null, 401);

        String credentials = "{\"username\":\"admin\",\"password\":\"password1\"}";
        request("POST", "/setup", credentials, 200);
        token = request("POST", "/auth/login", credentials, 200).path("token").asString();

        prepareCore();
        prepareRuntime();

        request("POST", "/instance", "{}", 400);
        request("POST", "/instance", "{\"name\":\"主服\",\"coreId\":1,\"javaId\":1,\"port\":0}", 400);
        request("POST", "/instance", "{\"name\":\"主服\",\"coreId\":99,\"javaId\":1,\"port\":25565}", 404);
        request("POST", "/instance", "{\"name\":\"主服\",\"coreId\":1,\"javaId\":99,\"port\":25565}", 404);

        JsonNode created = request("POST", "/instance",
                "{\"name\":\"主服\",\"coreId\":1,\"javaId\":1,\"port\":25565,\"remark\":\"测试\",\"gameMode\":\"creative\",\"difficulty\":\"hard\",\"whiteList\":true,\"onlineMode\":false,\"initialMemory\":768,\"maxMemory\":2048,\"maxPlayers\":30}", 200);
        long id = created.path("id").longValue();
        assertEquals("stopped", created.path("state").asString());
        assertEquals("creative", created.path("gameMode").asString());
        assertEquals("hard", created.path("difficulty").asString());
        assertTrue(created.path("whiteList").booleanValue());
        assertFalse(created.path("onlineMode").booleanValue());
        assertEquals(768, created.path("initialMemory").intValue());
        assertEquals(2048, created.path("maxMemory").intValue());
        assertEquals(30, created.path("maxPlayers").intValue());
        assertEquals(0, request("GET", "/instance/" + id + "/logs", null, 200).path("lines").size());
        Path directory = dataDirectory.resolve("instances").resolve(Long.toString(id));
        assertTrue(Files.isRegularFile(directory.resolve(CORE_FILE)));
        assertEquals("core", Files.readString(directory.resolve(CORE_FILE)));
        assertEquals("-Xms768M\n-Xmx2048M\n", Files.readString(directory.resolve("minehub-jvm.args")));

        request("POST", "/instance", "{\"name\":\"主服\",\"coreId\":1,\"javaId\":1,\"port\":25566}", 409);
        request("PATCH", "/core/1", "{\"fileName\":\"renamed.jar\"}", 409);
        request("DELETE", "/core/1", null, 409);
        request("DELETE", "/java/1", null, 409);
        assertTrue(Files.isRegularFile(directory.resolve(CORE_FILE)));

        JsonNode list = request("GET", "/instance", null, 200);
        assertEquals(1, list.size());
        assertEquals(created, list.path(0));
        assertEquals(created, request("GET", "/instance/" + id, null, 200));

        JsonNode config = request("GET", "/instance/" + id + "/config", null, 200);
        assertTrue(config.path("eula").booleanValue());
        assertEquals("25565", config.at("/properties/server-port").asString());
        assertEquals("主服", config.at("/properties/motd").asString());
        assertEquals("creative", config.at("/properties/gamemode").asString());
        assertEquals("hard", config.at("/properties/difficulty").asString());
        assertEquals("true", config.at("/properties/white-list").asString());
        assertEquals("false", config.at("/properties/online-mode").asString());
        assertEquals("30", config.at("/properties/max-players").asString());
        assertEquals(2048, jdbc.queryForObject("SELECT MAX_MEMORY FROM MC_INSTANCES WHERE ID = ?", Integer.class, id));

        request("PATCH", "/instance/" + id + "/config/properties",
                "{\"properties\":{\"difficulty\":\"normal\",\"server-port\":\"25580\"}}", 200);
        assertEquals(25580, request("GET", "/instance/" + id, null, 200).path("port").intValue());
        assertEquals("25580", request("GET", "/instance/" + id + "/config", null, 200).at("/properties/server-port").asString());
        assertEquals("normal", request("GET", "/instance/" + id, null, 200).path("difficulty").asString());
        assertEquals("normal", jdbc.queryForObject("SELECT DIFFICULTY FROM MC_INSTANCES WHERE ID = ?", String.class, id));

        request("PATCH", "/instance/" + id + "/config/properties", "{\"properties\":{\"motd\":\"\"}}", 200);
        assertTrue(request("GET", "/instance/" + id + "/config", null, 200).at("/properties").path("motd").isMissingNode());
        request("PATCH", "/instance/" + id + "/config/properties", "{\"properties\":{\"server-port\":\"\"}}", 400);
        request("PATCH", "/instance/" + id + "/config/properties", "{\"properties\":{\"server-port\":\"70000\"}}", 400);
        request("PATCH", "/instance/" + id + "/config/properties", "{\"properties\":{\"bad key\":\"x\"}}", 400);

        assertFalse(request("PATCH", "/instance/" + id + "/config/eula", "{\"eula\":false}", 200).path("eula").booleanValue());
        assertFalse(request("GET", "/instance/" + id + "/config", null, 200).path("eula").booleanValue());
        assertTrue(request("PATCH", "/instance/" + id + "/config/eula", "{\"eula\":true}", 200).path("eula").booleanValue());

        JsonNode second = request("POST", "/instance", "{\"name\":\"二服\",\"coreId\":1,\"javaId\":1,\"port\":25566}", 200);
        long secondId = second.path("id").longValue();
        request("PATCH", "/instance/" + secondId, "{\"name\":\"主服\",\"port\":25566}", 409);

        JsonNode updated = request("PATCH", "/instance/" + id, "{\"name\":\"新主服\",\"port\":25570,\"remark\":\"改\",\"gameMode\":\"adventure\",\"difficulty\":\"peaceful\",\"whiteList\":false,\"onlineMode\":true,\"initialMemory\":1024,\"maxMemory\":4096,\"maxPlayers\":50}", 200);
        assertEquals("新主服", updated.path("name").asString());
        assertEquals("adventure", updated.path("gameMode").asString());
        assertEquals("peaceful", updated.path("difficulty").asString());
        assertFalse(updated.path("whiteList").booleanValue());
        assertTrue(updated.path("onlineMode").booleanValue());
        assertEquals(50, updated.path("maxPlayers").intValue());
        assertEquals("-Xms1024M\n-Xmx4096M\n", Files.readString(directory.resolve("minehub-jvm.args")));
        assertEquals("adventure", request("GET", "/instance/" + id + "/config", null, 200).at("/properties/gamemode").asString());
        assertEquals("50", request("GET", "/instance/" + id + "/config", null, 200).at("/properties/max-players").asString());
        request("PATCH", "/instance/" + id, "{\"name\":\"新主服\",\"port\":25570,\"initialMemory\":8192}", 400);
        request("PATCH", "/instance/" + id, "{\"name\":\"新主服\",\"port\":25570,\"gameMode\":\"unknown\"}", 400);
        request("PATCH", "/instance/" + id, "{\"name\":\"新主服\",\"port\":25570,\"maxPlayers\":0}", 400);
        request("PATCH", "/instance/" + id + "/config/properties", "{\"properties\":{\"online-mode\":\"yes\"}}", 400);
        request("PATCH", "/instance/" + id + "/config/properties", "{\"properties\":{\"gamemode\":\"\"}}", 400);
        assertEquals(4096, request("GET", "/instance/" + id, null, 200).path("maxMemory").intValue());
        assertEquals(25570, updated.path("port").intValue());
        assertEquals("改", request("GET", "/instance/" + id, null, 200).path("remark").asString());
        assertEquals("25570", request("GET", "/instance/" + id + "/config", null, 200).at("/properties/server-port").asString());
        request("PATCH", "/instance/" + id, "{\"name\":\"\",\"port\":25570}", 400);
        request("PATCH", "/instance/999", "{\"name\":\"无\",\"port\":25570}", 404);
        request("GET", "/instance/999/logs", null, 404);
        request("POST", "/instance/999/start", null, 404);
        request("POST", "/instance/" + id + "/stop", null, 409);
        request("POST", "/instance/" + id + "/command", "{\"command\":\"list\"}", 409);

        request("DELETE", "/instance/" + id, null, 200);
        assertFalse(Files.exists(directory));
        request("GET", "/instance/" + id, null, 404);
        assertEquals(1, request("GET", "/instance", null, 200).size());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM MC_INSTANCES", Integer.class));
    }

    /** 准备可用的核心记录和核心文件 */
    private void prepareCore() throws IOException {
        Path file = dataDirectory.resolve("cores/paper").resolve(CORE_FILE);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "core");
        jdbc.update("INSERT INTO MC_CORES (ID, CORE_TYPE, VERSION, BUILD_NUMBER, FILE_NAME, FILE_SIZE, FILE_PATH, SHA256, CREATE_TIME, UPDATE_TIME)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                1L, "PAPER", "1.21.4", 1, CORE_FILE, 4, "cores/paper/" + CORE_FILE, "0".repeat(64));
    }

    /** 准备可用的 Java 运行环境记录和可执行文件 */
    private void prepareRuntime() throws IOException {
        String directory = "temurin-21-" + UUID.randomUUID();
        Path executable = Files.createDirectories(dataDirectory.resolve("runtimes").resolve(directory).resolve("bin"))
                .resolve("java.exe");
        Files.writeString(executable, "java");
        jdbc.update("INSERT INTO MC_JAVA (ID, VENDOR, MAJOR_VERSION, VERSION, OS, ARCHITECTURE, IMAGE_TYPE, JVM_IMPL, JAVA_PATH, CREATE_TIME, UPDATE_TIME)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                1L, "Eclipse Temurin", 21, "21.0.1", "windows", "x64", "jre", "hotspot",
                "runtimes/" + directory + "/bin/java.exe");
    }

    /**
     * 发送请求并校验业务码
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
