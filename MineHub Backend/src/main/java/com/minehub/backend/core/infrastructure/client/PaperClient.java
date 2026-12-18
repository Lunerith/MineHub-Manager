package com.minehub.backend.core.infrastructure.client;

import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.interfaces.vo.PaperBuildVO;
import com.minehub.backend.core.interfaces.vo.PaperProjectVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 请求 PaperMC 项目和构建信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class PaperClient {

    private static final String PAPER_PROJECT_URL = "https://fill.papermc.io/v3/projects/paper";
    private static final String PAPER_BUILDS_URL = PAPER_PROJECT_URL + "/versions/{version}/builds";

    private final NetworkService networkService;

    /** 获取 Paper 项目及版本信息 */
    public PaperProjectVO getVersions() {
        PaperProjectVO response;

        try { response = networkService.get(PAPER_PROJECT_URL, PaperProjectVO.class); }
        catch (RestClientException exception) { throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "获取 Paper 版本列表失败"); }

        if (response == null || response.versions() == null) {
            throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "Paper 版本列表响应无效");
        }

        return response;
    }

    /**
     * 请求指定版本的全部构建
     *
     * @param version Paper 版本
     */
    public PaperBuildVO[] getBuilds(String version) {
        String buildsUrl = UriComponentsBuilder.fromUriString(PAPER_BUILDS_URL).buildAndExpand(version).encode().toUriString();
        PaperBuildVO[] builds;

        try { builds = networkService.get(buildsUrl, PaperBuildVO[].class); }
        catch (RestClientException exception) { throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "获取 Paper 构建信息失败"); }
        if (builds == null) throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE, "Paper 构建信息响应无效");
        return builds;
    }
}
