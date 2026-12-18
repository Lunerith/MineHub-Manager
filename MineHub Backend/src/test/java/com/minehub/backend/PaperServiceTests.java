package com.minehub.backend;

import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.config.HttpClientConfig;
import com.minehub.backend.common.infrastructure.properties.HttpClientProperties;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.core.application.service.PaperService;
import com.minehub.backend.core.infrastructure.client.PaperClient;
import com.minehub.backend.core.infrastructure.persistence.mapper.CoreMapper;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.core.interfaces.dto.PaperDownloadDTO;
import com.minehub.backend.core.interfaces.vo.PaperBuildVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证 Paper 核心查询与下载
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class PaperServiceTests {

    @TempDir
    Path directory;

    /** 验证非法版本不会发起网络请求 */
    @Test
    void rejectsInvalidVersion() {
        NetworkService networkService = mock(NetworkService.class);
        PaperService service = new PaperService(mock(CoreMapper.class), networkService, new MineHubProperties(directory), new PaperClient(networkService));
        assertThrows(BusinessException.class, () -> service.download(new PaperDownloadDTO("../outside")));
        verifyNoInteractions(networkService);
    }

    /** 验证请求地址使用 DTO 中的版本号 */
    @Test
    void requestsBuildsForSelectedVersion() {
        NetworkService networkService = mock(NetworkService.class);
        PaperService service = new PaperService(mock(CoreMapper.class), networkService, new MineHubProperties(directory), new PaperClient(networkService));
        String url = "https://fill.papermc.io/v3/projects/paper/versions/1.21.4/builds";
        when(networkService.get(url, PaperBuildVO[].class)).thenReturn(new PaperBuildVO[0]);

        assertThrows(BusinessException.class, () -> service.download(new PaperDownloadDTO("1.21.4")));
        verify(networkService).get(url, PaperBuildVO[].class);
    }

    /** 验证实际 Paper 版本查询, 下载和重复下载 */
    @Test
    @EnabledIfSystemProperty(named = "paper.live", matches = "true")
    void downloadsRealPaperBuild() throws Exception {
        NetworkService networkService = new NetworkService(new HttpClientConfig().restClient(
                new HttpClientProperties(Duration.ofSeconds(5), Duration.ofSeconds(30),
                        "MineHub-Manager/1.0.0 (https://github.com/Lunerith/MineHub-Manager)")));
        CoreMapper mapper = mock(CoreMapper.class);
        when(mapper.insert(any(CoreEntity.class))).thenReturn(1);
        PaperService service = new PaperService(mapper, networkService, new MineHubProperties(directory), new PaperClient(networkService));
        assertTrue(service.getVersions().versions().values().stream().anyMatch(versions -> versions.contains("1.21.4")));
        Path file = directory.resolve("cores/paper").resolve(service.download(new PaperDownloadDTO("1.21.4")).fileName());
        assertEquals(directory.toAbsolutePath().normalize().resolve("cores/paper"), file.getParent());
        assertTrue(Files.size(file) > 0);
        assertThrows(BusinessException.class, () -> service.download(new PaperDownloadDTO("1.21.4")));
    }
}
