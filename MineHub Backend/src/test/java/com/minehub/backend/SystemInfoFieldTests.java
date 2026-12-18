package com.minehub.backend;

import com.minehub.backend.common.infrastructure.enums.CpuArchitecture;
import com.minehub.backend.common.infrastructure.enums.OperatingPlatform;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.system.application.service.SystemService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.info.BuildProperties;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证生产服务返回的系统信息及平台映射
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class SystemInfoFieldTests {

    /**
     * 验证当前系统字段和缺少构建信息时的返回值
     *
     * @param directory 测试数据目录
     */
    @Test
    void readsSystemInfo(@TempDir Path directory) {
        var provider = new DefaultListableBeanFactory().getBeanProvider(BuildProperties.class);
        var service = new SystemService(new MineHubProperties(directory), provider);
        var info = service.getSystemInfo();
        assertEquals(System.getProperty("os.name"), info.system().osName());
        assertEquals(System.getProperty("os.arch"), info.system().osArch());
        assertTrue(info.hardware().logicalProcessors() > 0);
        assertTrue(info.hardware().totalMemory() > 0);
        assertFalse(info.networkInterfaces().isEmpty());
        assertEquals(directory.toString(), info.application().dataDirectory());
        assertNull(info.application().applicationVersion());
    }

    /**
     * 验证处理器架构别名及标准编码
     *
     * @param name 原始架构名称
     * @param code 标准架构编码
     */
    @ParameterizedTest
    @CsvSource({"amd64,x64", "X86_64,x64", "aarch64,aarch64", "ARM64,aarch64"})
    void mapsArchitecture(String name, String code) {
        assertEquals(code, CpuArchitecture.fromName(name).getCode());
        assertEquals(CpuArchitecture.fromName(name), CpuArchitecture.fromCode(code));
    }

    /** 验证支持的平台和未知环境 */
    @Test
    void mapsPlatforms() {
        assertEquals(OperatingPlatform.WINDOWS, OperatingPlatform.fromName("Windows 11"));
        assertEquals(OperatingPlatform.LINUX, OperatingPlatform.fromName("Linux"));
        assertNull(OperatingPlatform.fromName("unknown"));
        assertNull(CpuArchitecture.fromName("unknown"));
    }
}
