package com.minehub.backend.java.infrastructure.client;

import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.utils.HashUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.java.interfaces.vo.AdoptiumAssetVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumBinaryVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumPackageVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Arrays;

/**
 * 查询并核对 Adoptium 运行环境构建
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class AdoptiumClient {

    private static final String JVM_IMPL = "hotspot";
    private static final String IMAGE_TYPE = "jre";
    private static final String ASSETS_URL = "https://api.adoptium.net/v3/assets/latest/{version}/" + JVM_IMPL;

    private final NetworkService networkService;

    /**
     * 查询并校验 Adoptium 构建信息
     *
     * @param version      Java 大版本
     * @param os           操作系统
     * @param architecture 系统架构
     * @return             Java 构建信息
     */
    public AdoptiumAssetVO getAsset(int version, String os, String architecture) {
        String url = UriComponentsBuilder.fromUriString(ASSETS_URL)
                .queryParam("architecture", architecture)
                .queryParam("image_type", IMAGE_TYPE)
                .queryParam("os", os)
                .queryParam("vendor", "eclipse")
                .buildAndExpand(version)
                .encode()
                .toUriString();

        AdoptiumAssetVO[] assets;

        try { assets = networkService.get(url, AdoptiumAssetVO[].class); }
        catch (RestClientException exception) {
            throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "获取 Java 运行环境信息失败");
        }

        if (assets == null || assets.length == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "当前系统没有可用的 Java 运行环境");
        }

        return Arrays.stream(assets)
                .filter(asset -> isValidAsset(asset, version, os, architecture))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "Java 运行环境下载信息无效"));
    }

    /**
     * 校验返回的构建是否符合请求条件
     *
     * @param asset        Java 构建信息
     * @param version      Java 大版本
     * @param os           操作系统
     * @param architecture 系统架构
     * @return             构建信息是否有效
     */
    private boolean isValidAsset(AdoptiumAssetVO asset, int version, String os, String architecture) {
        if (asset == null || asset.binary() == null || asset.version() == null) return false;

        AdoptiumBinaryVO binary = asset.binary();
        AdoptiumPackageVO packageInfo = binary.packageInfo();

        if (packageInfo == null
                || packageInfo.link() == null
                || !packageInfo.link().startsWith("https://")
                || !HashUtils.isSha256(packageInfo.checksum())
                || asset.version().openjdkVersion() == null
                || asset.version().openjdkVersion().isBlank()) {
            return false;
        }

        return Integer.valueOf(version).equals(asset.version().major())
                && os.equals(binary.os())
                && architecture.equals(binary.architecture())
                && IMAGE_TYPE.equals(binary.imageType())
                && JVM_IMPL.equals(binary.jvmImpl());
    }
}
