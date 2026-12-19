package com.minehub.backend.java.infrastructure.installer;

import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.enums.OperatingPlatform;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.java.application.service.JavaRuntimeService;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.java.infrastructure.client.AdoptiumClient;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import com.minehub.backend.java.interfaces.dto.JavaDownloadDTO;
import com.minehub.backend.java.interfaces.vo.AdoptiumAssetVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumBinaryVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumPackageVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumVersionVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证 Java 运行环境查询, 安装和失败回滚
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class JavaRuntimeTests {

    @TempDir
    Path directory;

    private final NetworkService network = mock(NetworkService.class);
    private final JavaRuntimeMapper mapper = mock(JavaRuntimeMapper.class);
    private final JavaRuntimeInstaller installer = spy(new JavaRuntimeInstaller(network));
    private final AdoptiumClient client = mock(AdoptiumClient.class);
    private final AdoptiumPackageVO file = new AdoptiumPackageVO("runtime.zip", "https://example.org/runtime.zip", "a".repeat(64), 1L);
    private final AdoptiumBinaryVO binary = new AdoptiumBinaryVO("windows", "x64", "jre", "hotspot", file);
    private final AdoptiumAssetVO asset = new AdoptiumAssetVO(binary, new AdoptiumVersionVO(21, "21.0.1"));
    private final JavaDownloadDTO request = new JavaDownloadDTO(21);
    private JavaRuntimeService service;

    /** 使用本地 ZIP 样本覆盖实际解压和移动流程, 不运行样本文件 */
    @BeforeEach
    void prepareRuntime() throws IOException {
        service = new JavaRuntimeService(client, installer, mapper, mock(InstanceReferences.class), new MineHubProperties(directory));
        when(client.getAsset(eq(21), anyString(), anyString())).thenReturn(asset);
        doNothing().when(installer).verifyJava(any());
        doAnswer(call -> {
            Path archive = call.getArgument(1);
            try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
                zip.putNextEntry(new ZipEntry("jdk/bin/java.exe"));
                zip.write(1);
                zip.closeEntry();
            }
            return null;
        }).when(network).download(eq(file.link()), any(), eq(file.checksum()));
    }

    /** 验证安装后只保留目标目录并按相对路径入库 */
    @Test
    void installsVerifiedRuntime() throws IOException {
        when(mapper.insert(any(JavaRuntimeEntity.class))).thenReturn(1);
        var runtime = service.download(request);
        Path path = Path.of(runtime.javaPath());
        assertFalse(path.isAbsolute());
        assertTrue(Files.isRegularFile(directory.resolve(path)));
        assertEquals("TEMURIN", runtime.vendor());
        assertEquals("21.0.1", runtime.version());
        verify(installer).verifyJava(any());
        try (var children = Files.list(directory.resolve("runtimes"))) { assertEquals(1, children.count()); }
    }

    /** 验证保存失败只清理本次安装的目录 */
    @Test
    void rollsBackOnSaveFailure() throws IOException {
        Path existing = Files.createDirectories(directory.resolve("runtimes/existing"));
        when(mapper.insert(any(JavaRuntimeEntity.class))).thenReturn(0);
        assertEquals(500, assertThrows(BusinessException.class, () -> service.download(request)).getCode());
        try (var children = Files.list(existing.getParent())) { assertEquals(java.util.List.of(existing), children.toList()); }
    }

    /** 验证可执行文件校验失败时清理工作目录 */
    @Test
    void cleansUpOnVerificationFailure() throws IOException {
        doThrow(new IOException("验证失败")).when(installer).verifyJava(any());
        assertThrows(IOException.class, () -> service.download(request));
        verifyNoInteractions(mapper);
        try (var children = Files.list(directory.resolve("runtimes"))) { assertEquals(0, children.count()); }
    }

    /** 验证下载中断时清理未完成的压缩包 */
    @Test
    void cleansUpOnTransferFailure() throws IOException {
        doThrow(new IOException("下载失败")).when(network).download(anyString(), any(), anyString());
        assertThrows(IOException.class, () -> service.download(request));
        verifyNoInteractions(mapper);
        try (var children = Files.list(directory.resolve("runtimes"))) { assertEquals(0, children.count()); }
    }

    /**
     * 验证异常记录不能指向非托管目录或越过运行环境根目录
     *
     * @param path 数据库中的异常相对路径
     */
    @ParameterizedTest
    @ValueSource(strings = {"../other/bin/java", "runtimes/other/bin/java", "runtimes/temurin-21-test/bin/java",
            "runtimes/temurin-17-568ea822-a472-4207-b66a-21db3f2983f3/bin/java", "runtimes/../other/bin/java"})
    void rejectsUnmanagedPaths(String path) {
        assertEquals(400, assertThrows(BusinessException.class,
                () -> installer.resolveDirectory(directory, path, 21)).getCode());
    }

    /** 验证安装目录中缺少可执行文件时保留原目录和数据库记录 */
    @Test
    void preservesMissingRuntime() throws IOException {
        Path target = Files.createDirectories(directory.resolve("runtimes/temurin-21-" + UUID.randomUUID()));
        String javaPath = directory.relativize(target.resolve("bin/java")).toString();
        var entity = JavaRuntimeEntity.builder().id(1L).majorVersion(21).javaPath(javaPath).build();
        when(mapper.selectById(1L)).thenReturn(entity);
        assertEquals(404, assertThrows(BusinessException.class, () -> service.delete(1L)).getCode());
        assertTrue(Files.isDirectory(target));
        verify(mapper).selectById(1L);
        verifyNoMoreInteractions(mapper);
    }

    /** 使用运行测试的本机 JDK 验证进程启动和退出 */
    @Test
    void verifiesLocalJava() throws IOException {
        boolean windows = OperatingPlatform.fromName(System.getProperty("os.name")) == OperatingPlatform.WINDOWS;
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        new JavaRuntimeInstaller(network).verifyJava(java);
    }

    /** 验证构建信息必须匹配请求平台和版本 */
    @Test
    void acceptsOnlyMatchingAssets() {
        var upstream = new AdoptiumClient(network);
        when(network.get(anyString(), eq(AdoptiumAssetVO[].class))).thenReturn(new AdoptiumAssetVO[]{null, asset});
        assertEquals(asset, upstream.getAsset(21, "windows", "x64"));
        assertEquals(503, assertThrows(BusinessException.class, () -> upstream.getAsset(21, "linux", "x64")).getCode());
        assertEquals(503, assertThrows(BusinessException.class, () -> upstream.getAsset(17, "windows", "x64")).getCode());
    }

    /** 验证无效版本不请求上游 */
    @Test
    void rejectsInvalidVersion() {
        assertEquals(400, assertThrows(BusinessException.class, () -> service.download(new JavaDownloadDTO(7))).getCode());
        verifyNoInteractions(client, mapper);
    }
}
