package com.minehub.backend.common.application.service;

import com.minehub.backend.common.infrastructure.utils.HashUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 提供外部网络请求服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class NetworkService {

    private final RestClient restClient;  // HTTP 客户端

    /**
     * 发送 GET 请求并转换响应
     *
     * @param url          请求地址
     * @param responseType 响应类型
     * @param <T>          响应数据类型
     * @return             响应数据
     */
    public <T> T get(String url, Class<T> responseType) {
        return restClient.get()
                .uri(url)
                .retrieve()
                .body(responseType);
    }

    /**
     * 下载远程文件并校验 SHA-256
     *
     * @param url    远程文件地址
     * @param target 目标文件路径
     * @param sha256 预期的 SHA-256
     * @throws IOException 创建目录, 写入文件或校验文件失败
     */
    public void download(String url, Path target, String sha256) throws IOException {
        Path file = target.toAbsolutePath().normalize();
        Path directory = file.getParent();

        // 自动创建目标目录
        Files.createDirectories(directory);

        // 先写入临时文件, 避免留下不完整的目标文件
        Path temporaryFile = Files.createTempFile(directory, ".download-", ".tmp");

        try {
            MessageDigest digest = HashUtils.newSha256();
            try (var output = new DigestOutputStream(Files.newOutputStream(temporaryFile), digest)) {
                transfer(URI.create(url), output);
            }

            // 文件关闭且摘要一致后才发布, 无需再次读取临时文件
            if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(sha256)) throw new IOException("文件 SHA-256 校验失败");

            // 目标文件已存在时不覆盖
            Files.move(temporaryFile, file);
        } catch (IOException | RuntimeException exception) {
            try { Files.deleteIfExists(temporaryFile); }
            catch (IOException cleanupException) { exception.addSuppressed(cleanupException); }
            throw exception;
        }
    }

    /**
     * 按上游已编码的地址传输文件并核对响应长度
     *
     * @param uri    下载地址
     * @param output 目标输出流
     */
    private void transfer(URI uri, OutputStream output) {
        restClient.get().uri(uri).exchange((request, response) -> {
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new RestClientException("文件下载失败, HTTP 状态码: " + response.getStatusCode());
            }

            // 校验实际下载长度
            long expectedSize = response.getHeaders().getContentLength();
            long actualSize = response.getBody().transferTo(output);
            if (expectedSize >= 0 && actualSize != expectedSize) {
                throw new RestClientException("文件下载不完整, 预期大小: " + expectedSize + ", 实际大小: " + actualSize);
            }
            return null;
        });
    }
}
