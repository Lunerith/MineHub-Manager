package com.minehub.backend;

import com.minehub.backend.backup.application.service.BackupService;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupTaskEntity;
import com.minehub.backend.backup.infrastructure.persistence.mapper.BackupTaskMapper;
import com.minehub.backend.backup.infrastructure.storage.BackupFiles;
import com.minehub.backend.common.infrastructure.utils.HashUtils;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证备份接口, 完整恢复和任务中断后的目录选择
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "minehub.security.password.iterations=1000"
})
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class BackupEndpointTests {

    @TempDir
    static Path root;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private org.mybatis.spring.SqlSessionTemplate sqlSession;
    @Autowired private BackupService service;
    @Autowired private BackupFiles paths;
    @MockitoSpyBean private BackupTaskMapper tasks;
    @MockitoSpyBean private InstanceMapper instanceMapper;
    @Autowired private InstanceOperationLocks locks;
    @Autowired private InstanceStateService states;
    @LocalServerPort int port;
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;
    private long instanceId;
    private Path instance;

    /**
     * 配置隔离数据目录
     *
     * @param registry 动态配置
     */
    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("minehub.data-directory", () -> root.toString());
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + root.resolve("backup-tests.db"));
    }

    /** 为每项测试创建独立实例与可验证资源 */
    @BeforeEach
    void prepare() throws Exception {
        for (String table : new String[]{"MC_BACKUP_TASKS", "MC_BACKUPS", "MC_INSTANCES", "MC_CORES", "MC_JAVA", "SYS_USER"}) jdbc.update("DELETE FROM " + table);
        token = null;
        request("POST", "/setup", Map.of("username", "admin", "password", "password1"), 200);
        token = request("POST", "/auth/login", Map.of("username", "admin", "password", "password1"), 200).path("token").asString();
        Path core = root.resolve("cores/paper/paper.jar");
        Files.createDirectories(core.getParent());
        Files.writeString(core, "core");
        jdbc.update("INSERT INTO MC_CORES (ID, CORE_TYPE, VERSION, BUILD_NUMBER, FILE_NAME, FILE_SIZE, FILE_PATH, SHA256, CREATE_TIME, UPDATE_TIME) VALUES (1, 'PAPER', '1.21.4', 1, 'paper.jar', 4, 'cores/paper/paper.jar', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", HashUtils.sha256(core));
        String runtime = "runtimes/temurin-21-" + UUID.randomUUID() + "/bin/java.exe";
        Files.createDirectories(root.resolve(runtime).getParent());
        Files.writeString(root.resolve(runtime), "java");
        jdbc.update("INSERT INTO MC_JAVA (ID, VENDOR, MAJOR_VERSION, VERSION, OS, ARCHITECTURE, IMAGE_TYPE, JVM_IMPL, JAVA_PATH, CREATE_TIME, UPDATE_TIME) VALUES (1, 'Temurin', 21, '21.0.1', 'windows', 'x64', 'jre', 'hotspot', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)", runtime);
        JsonNode created = request("POST", "/instance", Map.of("name", "主服", "coreId", 1, "javaId", 1, "port", 25565), 200);
        instanceId = created.path("id").longValue();
        instance = paths.instance(instanceId);
        Files.createDirectories(instance.resolve("custom-world"));
        Files.writeString(instance.resolve("custom-world/level.dat"), "original-world");
    }

    /** 验证备份, 下载, 设置同步, 完整恢复和删除实例后的备份保留 */
    @Test
    void managesBackupAndRestore() throws Exception {
        String savedToken = token;
        token = null;
        request("GET", "/backups", null, 401);
        token = savedToken;
        InstanceRunFiles runFiles = new InstanceRunFiles();
        runFiles.create(root, instanceId);
        request("GET", "/backups/999/download", null, 404);
        long backupId = backup();
        assertThrows(com.minehub.backend.common.infrastructure.exception.BusinessException.class, () -> {
            synchronized (locks.forInstance(instanceId)) {
                states.markStarting(instanceId);
                service.create(instanceId, null);
            }
        });
        states.remove(instanceId);
        states.initialize(instanceId);
        Path archive = paths.archive(instanceId, backupId);
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            assertTrue(zip.stream().noneMatch(entry -> entry.getName().contains(".minehub")));
            assertNotNull(zip.getEntry("files/custom-world/level.dat"));
        }
        HttpRequest download = HttpRequest.newBuilder(uri("/backups/" + backupId + "/download")).header("Authorization", token).build();
        byte[] bytes = client.send(download, HttpResponse.BodyHandlers.ofByteArray()).body();
        assertArrayEquals(Files.readAllBytes(archive), bytes);
        Files.writeString(instance.resolve("custom-world/level.dat"), "changed-world");
        Files.writeString(instance.resolve("extra-file"), "remove-on-restore");
        request("PATCH", "/instance/" + instanceId, Map.of("name", "当前名称", "port", 25566, "maxPlayers", 40, "maxMemory", 4096), 200);
        request("POST", "/instance/" + instanceId + "/restores", Map.of("backupId", backupId, "confirmed", false), 400);
        JsonNode restored = request("POST", "/instance/" + instanceId + "/restores", Map.of("backupId", backupId, "confirmed", true), 200);
        await(restored.path("id").longValue(), "succeeded");
        assertEquals("original-world", Files.readString(instance.resolve("custom-world/level.dat")));
        assertFalse(Files.exists(instance.resolve("extra-file")));
        assertFalse(Files.exists(instance.resolve(".minehub")));
        JsonNode detail = request("GET", "/instance/" + instanceId, null, 200);
        assertEquals("当前名称", detail.path("name").asString());
        assertEquals(25565, detail.path("port").intValue());
        assertEquals(20, detail.path("maxPlayers").intValue());
        assertEquals(1024, detail.path("maxMemory").intValue());
        assertEquals("-Xms512M\n-Xmx1024M\n", Files.readString(instance.resolve("minehub-jvm.args")));
        request("DELETE", "/instance/" + instanceId, null, 200);
        request("DELETE", "/core/1", null, 409);
        request("DELETE", "/java/1", null, 409);
        assertEquals(1, request("GET", "/backups", null, 200).size());
        request("DELETE", "/backups/" + backupId, null, 200);
        assertFalse(Files.exists(archive));
        assertEquals(0, request("GET", "/backups", null, 200).size());
    }

    /**
     * 验证实例更新和任务提交失败均回滚文件及数据库
     *
     * @param afterUpdate 是否在实例更新后模拟事务失败
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restoresOriginalWhenTransactionFails(boolean afterUpdate) throws Exception {
        long backupId = backup();
        Files.writeString(instance.resolve("custom-world/level.dat"), "current-world");
        request("PATCH", "/instance/" + instanceId, Map.of("name", "主服", "port", 25566), 200);
        if (afterUpdate) {
            doAnswer(invocation -> {
                BackupTaskEntity value = invocation.getArgument(0);
                if ("restore".equals(value.getType()) && "committed".equals(value.getPhase())) {
                    throw new org.springframework.dao.DataAccessResourceFailureException("模拟任务提交失败");
                }
                return sqlSession.getMapper(BackupTaskMapper.class).update(value, invocation.getArgument(1));
            }).when(tasks).update(any(BackupTaskEntity.class), org.mockito.ArgumentMatchers.<Wrapper<BackupTaskEntity>>any());
        } else {
            doThrow(new org.springframework.dao.DataAccessResourceFailureException("模拟实例更新失败"))
                    .when(instanceMapper).update(any(InstanceEntity.class), org.mockito.ArgumentMatchers.<Wrapper<InstanceEntity>>any());
        }
        JsonNode task = request("POST", "/instance/" + instanceId + "/restores", Map.of("backupId", backupId, "confirmed", true), 200);
        await(task.path("id").longValue(), "failed");
        assertEquals("current-world", Files.readString(instance.resolve("custom-world/level.dat")));
        assertEquals(25566, request("GET", "/instance/" + instanceId, null, 200).path("port").intValue());
        assertEquals("25566", request("GET", "/instance/" + instanceId + "/config", null, 200).at("/properties/server-port").asString());
    }

    /** 验证损坏归档在替换前失败并保留原数据 */
    @Test
    void rejectsCorruptedBackup() throws Exception {
        long backupId = backup();
        Files.writeString(paths.archive(instanceId, backupId), "broken");
        JsonNode task = request("POST", "/instance/" + instanceId + "/restores", Map.of("backupId", backupId, "confirmed", true), 200);
        await(task.path("id").longValue(), "failed");
        assertEquals("original-world", Files.readString(instance.resolve("custom-world/level.dat")));
        locks.requireAvailable(instanceId);
    }

    /** 验证受管配置不一致时拒绝发布备份 */
    @Test
    void rejectsSettingsMismatch() throws Exception {
        Files.writeString(instance.resolve("server.properties"), "server-port=25566\n");
        JsonNode task = request("POST", "/instance/" + instanceId + "/backups", null, 200);
        await(task.path("id").longValue(), "failed");
        assertEquals(0, request("GET", "/backups", null, 200).size());
    }

    /**
     * 验证各目录切换阶段中断后选择原实例
     *
     * @param phase 中断阶段
     */
    @ParameterizedTest
    @ValueSource(strings = {"extracting", "swapping", "old-moved", "installed", "rolling-back"})
    void rollsBackInterruptedRestore(String phase) throws Exception {
        BackupTaskEntity task = interruptedTask(phase, "running");
        Path staging = paths.staging(task.getId());
        if (!phase.equals("extracting") && !phase.equals("rolling-back")) Files.move(instance, paths.rollback(task.getId()));
        if (phase.equals("installed")) {
            Files.createDirectories(instance);
            Files.writeString(instance.resolve("new-world"), "new");
        } else {
            Files.createDirectories(staging);
            Files.writeString(staging.resolve("new-world"), "new");
        }
        request("POST", "/instance/" + instanceId + "/start", null, 409);
        request("GET", "/instance/" + instanceId + "/config", null, 409);
        service.run(null);
        assertEquals("failed", tasks.selectById(task.getId()).getStatus());
        assertEquals("original-world", Files.readString(instance.resolve("custom-world/level.dat")));
        assertFalse(Files.exists(staging));
        assertFalse(Files.exists(paths.rollback(task.getId())));
        locks.requireAvailable(instanceId);
    }

    /** 验证提交后中断只清理旧目录, 不回滚新实例 */
    @Test
    void keepsCommittedRestore() throws Exception {
        BackupTaskEntity task = interruptedTask("committed", "succeeded");
        task.setCleanupNotice("待清理");
        tasks.updateById(task);
        Files.move(instance, paths.rollback(task.getId()));
        Files.createDirectories(instance);
        Files.writeString(instance.resolve("new-world"), "new");
        service.run(null);
        assertTrue(Files.exists(instance.resolve("new-world")));
        assertFalse(Files.exists(paths.rollback(task.getId())));
        assertNull(tasks.selectById(task.getId()).getCleanupNotice());
    }

    /** 验证不明确运行记录保持阻塞, 人工排查后可重试回滚 */
    @Test
    void retriesBlockedRecoveryAfterManualInspection() throws Exception {
        InstanceRunFiles runs = new InstanceRunFiles();
        Path run = runs.create(root, instanceId);
        runs.claimActive(root, instanceId, run.getFileName().toString());
        BackupTaskEntity task = interruptedTask("installed", "running");
        Path old = paths.rollback(task.getId());
        Files.move(instance, old);
        Files.createDirectory(instance);
        Files.writeString(instance.resolve("new-world"), "new");
        service.run(null);
        assertEquals("blocked", tasks.selectById(task.getId()).getStatus());
        request("POST", "/instance/" + instanceId + "/start", null, 409);
        Files.delete(old.resolve(".minehub/active"));
        request("POST", "/backup-tasks/" + task.getId() + "/recover", null, 200);
        await(task.getId(), "failed");
        assertEquals("original-world", Files.readString(instance.resolve("custom-world/level.dat")));
        locks.requireAvailable(instanceId);
    }

    /**
     * 建立模拟中断的任务记录
     *
     * @param phase  执行阶段
     * @param status 任务状态
     */
    private BackupTaskEntity interruptedTask(String phase, String status) {
        BackupTaskEntity task = BackupTaskEntity.builder().instanceId(instanceId).backupId(1L).coreId(1L).javaId(1L)
                .type("restore").status(status).phase(phase).processedBytes(0L).totalBytes(0L).build();
        tasks.insert(task);
        return task;
    }

    /** 创建并等待可用备份 */
    private long backup() throws Exception {
        JsonNode task = request("POST", "/instance/" + instanceId + "/backups", Map.of("remark", "测试备份"), 200);
        await(task.path("id").longValue(), "succeeded");
        return task.path("backupId").longValue();
    }

    /**
     * 等待异步任务结束
     *
     * @param id       任务 ID
     * @param expected 预期状态
     */
    private void await(long id, String expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        JsonNode task;
        do {
            task = request("GET", "/backup-tasks/" + id, null, 200);
            if (java.util.Set.of("succeeded", "failed", "blocked").contains(task.path("status").asString())) break;
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        assertEquals(expected, task.path("status").asString(), task.toString());
    }

    /**
     * 发送请求并校验业务码
     *
     * @param method HTTP 方法
     * @param path   接口路径
     * @param body   请求体
     * @param code   预期业务码
     */
    private JsonNode request(String method, String path, Object body, int code) throws Exception {
        var request = HttpRequest.newBuilder(uri(path));
        if (token != null) request.header("Authorization", token);
        if (body != null) request.header("Content-Type", "application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        JsonNode response = json.readTree(client.send(request.build(), HttpResponse.BodyHandlers.ofString()).body());
        assertEquals(code, response.path("code").intValue(), path + response);
        return response.path("data");
    }

    /**
     * 获取本次隔离服务地址
     *
     * @param path 接口路径
     */
    private URI uri(String path) { return URI.create("http://127.0.0.1:" + port + "/api" + path); }
}
