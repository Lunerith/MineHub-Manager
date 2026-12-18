package com.minehub.backend;

import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.config.HttpClientConfig;
import com.minehub.backend.common.infrastructure.properties.HttpClientProperties;
import com.minehub.backend.common.infrastructure.utils.HashUtils;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证文件下载和失败清理
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class NetworkServiceTests {

    private static final String CONTENT_SHA256 = "14de27469ad0da9aeab2bf8beb626fe34925501275dc2e563b4ec9e0c32a2f1b";

    @TempDir
    Path directory;

    private HttpServer server;
    private NetworkService networkService;
    private final AtomicReference<String> rawPath = new AtomicReference<>();
    private final AtomicReference<String> userAgent = new AtomicReference<>();

    /** 启动本地测试服务 */
    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/file", exchange -> {
            rawPath.set(exchange.getRequestURI().getRawPath());
            userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            byte[] content = "下载内容".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, rawPath.get().endsWith("/chunked") ? 0 : content.length);
            try (var output = exchange.getResponseBody()) { output.write(content); }
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        networkService = new NetworkService(new HttpClientConfig().restClient(
                new HttpClientProperties(Duration.ofSeconds(5), Duration.ofSeconds(30),
                        "MineHub-Manager/1.0.0 (https://github.com/Lunerith/MineHub-Manager)")));
    }

    /** 关闭本地测试服务 */
    @AfterEach
    void stopServer() { if (server != null) server.stop(0); }

    /** 验证自动建目录, 文件内容和公共请求头 */
    @Test
    void downloadsFileIntoNewDirectory() throws IOException {
        Path file = directory.resolve("nested/files/paper.jar");
        networkService.download(url("/file"), file, CONTENT_SHA256);
        assertEquals("下载内容", Files.readString(file));
        assertTrue(userAgent.get().contains("MineHub-Manager/1.0.0"));
        assertOnlyFile(file.getParent(), file);
    }

    /** 验证上游链接中已编码的加号保持原样 */
    @Test
    void preservesEncodedDownloadPath() throws IOException {
        String path = "/file/jdk-21.0.13.1%2B2/runtime.zip";
        networkService.download(url(path), directory.resolve("runtime.zip"), CONTENT_SHA256);
        assertEquals(path, rawPath.get());
    }

    /** 验证分块响应未声明总长度时仍按实际内容校验 */
    @Test
    void verifiesChunkedDownload() throws IOException {
        Path file = directory.resolve("chunked.jar");
        networkService.download(url("/file/chunked"), file, CONTENT_SHA256.toUpperCase(java.util.Locale.ROOT));
        assertEquals("下载内容", Files.readString(file));
    }

    /** 验证请求失败时清理临时文件 */
    @Test
    void removesTemporaryFileWhenRequestFails() throws IOException {
        Path file = directory.resolve("failed/paper.jar");
        assertThrows(RestClientException.class, () -> networkService.download(url("/missing"), file, CONTENT_SHA256));
        assertFalse(Files.exists(file));
        try (Stream<Path> files = Files.list(file.getParent())) { assertEquals(0, files.count()); }
    }

    /** 验证传输中断时不会保留不完整文件 */
    @Test
    void removesTemporaryFileWhenDownloadIsInterrupted() throws Exception {
        Path file = directory.resolve("interrupted/paper.jar");
        try (ServerSocket socket = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            Thread sender = Thread.ofVirtual().start(() -> {
                try (var connection = socket.accept()) {
                    var input = new java.io.BufferedReader(new java.io.InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                    while (!input.readLine().isEmpty()) { }
                    var output = connection.getOutputStream();
                    output.write("HTTP/1.1 200 OK\r\nContent-Length: 1024\r\nConnection: close\r\n\r\nabc".getBytes(StandardCharsets.US_ASCII));
                    output.flush();
                } catch (IOException exception) { throw new RuntimeException(exception); }
            });
            String address = "http://127.0.0.1:" + socket.getLocalPort() + "/file";
            RestClientException exception = assertThrows(RestClientException.class, () -> networkService.download(address, file, CONTENT_SHA256));
            assertTrue(exception.getMessage().contains("文件下载不完整"), exception.getMessage());
            sender.join();
        }
        assertFalse(Files.exists(file));
        try (Stream<Path> files = Files.list(file.getParent())) { assertEquals(0, files.count()); }
    }

    /** 验证已有文件不会被覆盖 */
    @Test
    void preservesExistingFile() throws IOException {
        Path file = directory.resolve("paper.jar");
        Files.writeString(file, "原始内容");
        assertThrows(IOException.class, () -> networkService.download(url("/file"), file, CONTENT_SHA256));
        assertEquals("原始内容", Files.readString(file));
        assertOnlyFile(directory, file);
    }

    /** 验证哈希错误时清理临时文件 */
    @Test
    void removesTemporaryFileWhenHashDoesNotMatch() throws IOException {
        Path file = directory.resolve("hash/paper.jar");
        IOException exception = assertThrows(IOException.class, () -> networkService.download(url("/file"), file, "0".repeat(64)));
        assertEquals("文件 SHA-256 校验失败", exception.getMessage());
        assertFalse(Files.exists(file));
        try (Stream<Path> files = Files.list(file.getParent())) { assertEquals(0, files.count()); }
    }

    /** 验证已知文件的哈希及大小写匹配 */
    @Test
    void verifiesKnownSha256() throws IOException {
        Path file = directory.resolve("hash.txt");
        Files.writeString(file, "下载内容");
        assertEquals(CONTENT_SHA256, HashUtils.sha256(file));
        assertTrue(HashUtils.matchesSha256(file, CONTENT_SHA256.toUpperCase(java.util.Locale.ROOT)));
        assertFalse(HashUtils.matchesSha256(file, "0".repeat(64)));
        assertFalse(HashUtils.matchesSha256(file, null));
    }

    /**
     * 构造本地服务地址
     *
     * @param path 请求路径
     * @return     请求地址
     */
    private String url(String path) { return "http://127.0.0.1:" + server.getAddress().getPort() + path; }

    /**
     * 校验目录仅包含目标文件
     *
     * @param parent 目录路径
     * @param file   目标文件
     */
    private void assertOnlyFile(Path parent, Path file) throws IOException {
        try (Stream<Path> files = Files.list(parent)) { assertEquals(java.util.List.of(file), files.toList()); }
    }
}
