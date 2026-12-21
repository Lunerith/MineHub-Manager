package com.minehub.backend;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.instance.application.service.InstanceService;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceRunProtection;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.instance.interfaces.dto.InstanceUpdateDTO;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证实例配置回滚与 JVM 内存参数的实际读取
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceSettingsTests {

    @TempDir
    Path root;

    /** 验证数据库更新失败后同时恢复服务端配置与 JVM 参数 */
    @Test
    void restoresSettingsWhenDatabaseUpdateFails() throws Exception {
        verifyRollback(false);
    }

    /** 验证 JVM 参数文件写入失败后恢复已写入的服务端配置 */
    @Test
    void restoresSettingsWhenJvmFileWriteFails() throws Exception {
        verifyRollback(true);
    }

    /** 验证生成的参数文件能被实际 Java 进程读取 */
    @Test
    void launchesJavaWithMemoryArgumentFile() throws Exception {
        InstanceConfigFiles files = new InstanceConfigFiles();
        InstanceEntity instance = InstanceEntity.builder().name("测试").port(25565).initialMemory(32).maxMemory(64).build();
        files.writeJvmArguments(root, instance);
        Path output = root.resolve("java-output");
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + root.resolve("minehub-jvm.args"), "-XX:+PrintFlagsFinal", "-version")
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue());
            String flags = Files.readString(output);
            assertTrue(flags.matches("(?s).*InitialHeapSize\\s*=\\s*33554432.*"));
            assertTrue(flags.matches("(?s).*MaxHeapSize\\s*=\\s*67108864.*"));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
        }
    }

    /**
     * 模拟更新失败并检查两个文件保留原内容和无关属性
     *
     * @param fileFailure 是否模拟参数文件写入失败
     */
    private void verifyRollback(boolean fileFailure) throws Exception {
        InstanceMapper mapper = mock(InstanceMapper.class);
        InstanceEntity original = InstanceEntity.builder().id(1L).name("主服").port(25565).build();
        when(mapper.selectById(1L)).thenReturn(original);
        InstanceConfigFiles files = spy(new InstanceConfigFiles());
        Path directory = files.resolveDirectory(root, 1L);
        files.initializeIfAbsent(directory, original);
        files.writeSettings(directory, original);
        Map<String, String> properties = files.readProperties(directory);
        properties.put("level-name", "自有世界");
        files.writeProperties(directory, properties);
        byte[] snapshot = files.readPropertiesBytes(directory);
        byte[] jvmSnapshot = files.readJvmArguments(directory);
        if (fileFailure) doThrow(new IOException("模拟写入失败")).when(files).writeJvmArguments(eq(directory), any());
        var settings = new MineHubProperties(root);
        var service = new InstanceService(mapper, mock(CoreService.class), mock(JavaRuntimeMapper.class),
                mock(JavaRuntimeInstaller.class), files, mock(AgentSessionService.class), new InstanceOperationLocks(),
                new InstanceRunProtection(new InstanceRunFiles(), settings), new InstanceStateService(mock(MessageService.class)),
                new InstanceLogService(mock(MessageService.class), mapper), mock(InstanceReferences.class), settings);
        var request = new InstanceUpdateDTO("主服", 25566, "creative", "hard", true, false, 1024, 2048, 30, null);
        if (fileFailure) assertThrows(IOException.class, () -> service.update(1L, request));
        else assertThrows(BusinessException.class, () -> service.update(1L, request));
        assertArrayEquals(snapshot, files.readPropertiesBytes(directory));
        assertArrayEquals(jvmSnapshot, files.readJvmArguments(directory));
        assertEquals("survival", original.getGameMode());
        assertEquals(25565, original.getPort());
    }
}
