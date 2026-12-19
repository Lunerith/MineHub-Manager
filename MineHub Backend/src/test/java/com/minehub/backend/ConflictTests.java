package com.minehub.backend;

import com.minehub.backend.auth.application.service.AuthService;
import com.minehub.backend.auth.interfaces.dto.LoginDTO;
import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.security.PasswordHasher;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.core.application.service.PaperService;
import com.minehub.backend.core.infrastructure.client.PaperClient;
import com.minehub.backend.core.infrastructure.persistence.mapper.CoreMapper;
import com.minehub.backend.core.interfaces.dto.CoreUpdateDTO;
import com.minehub.backend.core.interfaces.dto.PaperDownloadDTO;
import com.minehub.backend.core.interfaces.vo.CoreVO;
import com.minehub.backend.core.interfaces.vo.PaperBuildVO;
import com.minehub.backend.core.interfaces.vo.PaperChecksumsVO;
import com.minehub.backend.core.interfaces.vo.PaperDownloadVO;
import com.minehub.backend.core.interfaces.vo.PaperDownloadsVO;
import com.minehub.backend.setup.application.service.SetupService;
import com.minehub.backend.user.application.service.UserService;
import com.minehub.backend.user.interfaces.dto.UserCreateDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证单账户和核心构建唯一约束的冲突处理
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:sqlite:file:conflict-test?mode=memory&cache=shared",
        "minehub.security.password.iterations=1000"
})
class ConflictTests {

    @Autowired
    private SetupService setupService;

    @Autowired
    private AuthService authService;

    @Autowired
    private UserService userService;

    @Autowired
    private CoreMapper coreMapper;

    @Autowired
    private InstanceReferences instanceReferences;

    @MockitoSpyBean
    private PasswordHasher passwordHasher;

    /** 验证校验密码期间发生改密后无法继续签发旧会话 */
    @Test
    void rejectsLoginWithStaleCredentials() throws Exception {
        try {
            setupService.initialize(new UserCreateDTO("admin", "password1", null));
            CountDownLatch verified = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            doAnswer(call -> {
                Object matches = call.callRealMethod();
                verified.countDown();
                assertTrue(release.await(10, TimeUnit.SECONDS));
                return matches;
            }).when(passwordHasher).matches(eq("password1"), anyString());

            try (var executor = Executors.newSingleThreadExecutor()) {
                var login = executor.submit(() -> assertThrows(BusinessException.class,
                        () -> authService.login(new LoginDTO("admin", "password1"))));
                try {
                    assertTrue(verified.await(10, TimeUnit.SECONDS));
                    userService.updatePassword(userService.findByUsername("admin"), passwordHasher.encode("password2"));
                } finally { release.countDown(); }
                assertEquals(401, login.get().getCode());
            }
        } finally {
            var account = userService.findByUsername("admin");
            if (account != null) userService.removeById(account.getId());
        }
    }

    /** 让后提交的请求在检查通过后等待另一账户完成初始化 */
    @Test
    void handlesConcurrentSetup() throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(call -> {
            ready.countDown();
            assertTrue(release.await(10, TimeUnit.SECONDS));
            return call.callRealMethod();
        }).when(passwordHasher).encode("password2");

        try (var executor = Executors.newSingleThreadExecutor()) {
            var delayed = executor.submit(() -> assertThrows(BusinessException.class,
                    () -> setupService.initialize(new UserCreateDTO("second", "password2", null))));
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
                setupService.initialize(new UserCreateDTO("first", "password1", null));
            } finally { release.countDown(); }
            assertEquals(409, delayed.get().getCode());
            assertEquals(1, userService.count());
        } finally {
            var account = userService.findByUsername("first");
            if (account != null) userService.removeById(account.getId());
        }
    }

    /**
     * 验证已改名的构建不会再次下载
     *
     * @param directory 隔离数据目录
     */
    @Test
    void detectsRenamedBuild(@TempDir Path directory) throws Exception {
        NetworkService network = mock(NetworkService.class);
        var file = new PaperDownloadVO("paper.jar", new PaperChecksumsVO("a".repeat(64)), 1, "https://example.org/file");
        var build = new PaperBuildVO(232, null, "STABLE", null, new PaperDownloadsVO(file));
        when(network.get(anyString(), eq(PaperBuildVO[].class))).thenReturn(new PaperBuildVO[]{build});
        doAnswer(call -> {
            Path target = call.getArgument(1);
            Files.createDirectories(target.getParent());
            Files.writeString(target, "x");
            return null;
        }).when(network).download(anyString(), any(), anyString());

        MineHubProperties properties = new MineHubProperties(directory);
        PaperService paper = new PaperService(coreMapper, network, properties, new PaperClient(network));
        PaperDownloadDTO dto = new PaperDownloadDTO("1.21.4");
        CoreVO result = paper.download(dto);
        CoreService cores = new CoreService(instanceReferences, properties);
        ReflectionTestUtils.setField(cores, "baseMapper", coreMapper);
        cores.update(result.id(), new CoreUpdateDTO("renamed.jar", null));

        assertEquals(409, assertThrows(BusinessException.class, () -> paper.download(dto)).getCode());
        verify(network, times(1)).download(anyString(), any(), anyString());
        assertEquals("x", Files.readString(directory.resolve("cores/paper/renamed.jar")));
        assertEquals(1, cores.count());
    }
}
