package com.minehub.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.info.BuildProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证初始化和认证接口的完整流程
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:sqlite:file:authentication-test?mode=memory&cache=shared",
        "minehub.security.password.iterations=1000"
})
class AuthenticationFlowTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BuildProperties buildProperties;

    @Autowired
    private ObjectMapper mapper;

    private final HttpClient client = HttpClient.newHttpClient();

    /** 验证单账户初始化, 登录, 退出和修改密码 */
    @Test
    void initializesAndAuthenticatesSingleAccount() throws Exception {
        assertFalse(request("GET", "/setup/status", null, null).at("/data/initialized").booleanValue());
        assertCode(401, request("GET", "/system", null, null));
        assertCode(401, request("POST", "/auth/logout", null, null));
        assertCode(401, request("PATCH", "/auth/password", "{\"oldPassword\":\"password1\",\"newPassword\":\"password2\"}", null));
        assertCode(400, request("POST", "/setup", "{\"username\":\"admin\",\"password\":\"short\"}", null));
        assertCode(200, request("POST", "/setup", "{\"username\":\"admin\",\"password\":\"password1\",\"nickname\":\"管理员\"}", null));
        assertNotEquals("password1", jdbcTemplate.queryForObject("SELECT PASSWORD FROM SYS_USER", String.class));
        assertTrue(request("GET", "/setup/status", null, null).at("/data/initialized").booleanValue());
        assertCode(409, request("POST", "/setup", "{\"username\":\"other\",\"password\":\"password2\"}", null));
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                "INSERT INTO SYS_USER (ID, USERNAME, PASSWORD, CREATE_TIME, UPDATE_TIME) VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                2L, "other", "hash"));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM SYS_USER", Integer.class));

        assertCode(401, request("POST", "/auth/login", "{\"username\":\"admin\",\"password\":\"wrongpass\"}", null));
        JsonNode login = request("POST", "/auth/login", "{\"username\":\"admin\",\"password\":\"password1\"}", null);
        assertCode(200, login);
        JsonNode user = login.at("/data/user");
        assertEquals("admin", user.path("username").asString());
        assertTrue(user.hasNonNull("lastLoginTime"));
        assertFalse(user.has("password"));
        String token = login.at("/data/token").asString();
        assertFalse(token.isBlank());

        assertTrue(request("GET", "/core", null, token).at("/data").isArray());
        JsonNode system = request("GET", "/system", null, token);
        assertCode(200, system);
        assertEquals(System.getProperty("os.name"), system.at("/data/system/osName").asString());
        assertEquals(System.getProperty("os.arch"), system.at("/data/system/osArch").asString());
        assertEquals(System.getProperty("java.version"), system.at("/data/application/javaVersion").asString());
        assertEquals(buildProperties.getVersion(), system.at("/data/application/applicationVersion").asString());
        assertTrue(system.at("/data/hardware/totalMemory").longValue() > 0);
        JsonNode interfaces = system.at("/data/networkInterfaces");
        assertTrue(interfaces.isArray());
        assertTrue(interfaces.path(0).path("ipv4Addresses").isArray());
        assertTrue(interfaces.path(0).path("ipv6Addresses").isArray());

        assertCode(200, request("GET", "/user/current", null, token));
        JsonNode updated = request("PATCH", "/user/current", "{\"nickname\":\"新昵称\"}", token);
        assertEquals("新昵称", updated.at("/data/nickname").asString());
        assertEquals("新昵称", request("GET", "/user/current", null, token).at("/data/nickname").asString());
        assertCode(400, request("PATCH", "/user/current", "{", token));
        assertCode(400, request("GET", "/core/invalid", null, token));
        assertCode(400, request("PATCH", "/auth/password", "{\"oldPassword\":\"wrongpass\",\"newPassword\":\"password2\"}", token));
        assertCode(400, request("PATCH", "/auth/password", "{\"oldPassword\":\"password1\",\"newPassword\":\"short\"}", token));
        assertCode(200, request("PATCH", "/auth/password", "{\"oldPassword\":\"password1\",\"newPassword\":\"password2\"}", token));
        assertCode(401, request("GET", "/user/current", null, token));
        assertCode(401, request("POST", "/auth/login", "{\"username\":\"admin\",\"password\":\"password1\"}", null));
        assertCode(200, request("POST", "/auth/login", "{\"username\":\"admin\",\"password\":\"password2\"}", null));

        JsonNode relogin = request("POST", "/auth/login", "{\"username\":\"admin\",\"password\":\"password2\"}", null);
        assertCode(200, relogin);
        String newToken = relogin.at("/data/token").asString();
        assertCode(200, request("POST", "/auth/logout", null, newToken));
        assertCode(401, request("GET", "/user/current", null, newToken));
    }

    /**
     * 发送测试请求
     *
     * @param method 请求方法
     * @param path   接口路径
     * @param body   请求体
     * @param token  登录令牌
     * @return       响应内容
     */
    private JsonNode request(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path));
        if (token != null) builder.header("Authorization", token);
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return mapper.readTree(client.send(builder.build(), HttpResponse.BodyHandlers.ofString()).body());
    }

    /**
     * 校验统一响应编码
     *
     * @param code 响应编码
     * @param body 响应内容
     */
    private void assertCode(int code, JsonNode body) {
        assertEquals(code, body.path("code").intValue());
    }
}
