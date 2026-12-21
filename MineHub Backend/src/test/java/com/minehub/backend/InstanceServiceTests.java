package com.minehub.backend;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.instance.application.service.InstanceLogService;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.application.service.InstanceRunProtection;
import com.minehub.backend.instance.application.service.InstanceService;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.instance.interfaces.dto.InstanceCreateDTO;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证实例创建时对已有目录的保护
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceServiceTests {

    @TempDir
    Path root;

    /** 验证实例目录已存在时不清理或覆盖原目录 */
    @Test
    void preservesExistingDirectoryOnIdCollision() throws Exception {
        InstanceMapper mapper = mock(InstanceMapper.class);
        CoreService cores = mock(CoreService.class);
        JavaRuntimeMapper runtimes = mock(JavaRuntimeMapper.class);
        JavaRuntimeInstaller installer = mock(JavaRuntimeInstaller.class);
        var states = new InstanceStateService(mock(MessageService.class));
        var logs = new InstanceLogService(mock(MessageService.class), mapper);
        var service = new InstanceService(mapper, cores, runtimes, installer, new InstanceConfigFiles(),
                mock(AgentSessionService.class), new InstanceOperationLocks(),
                new InstanceRunProtection(new InstanceRunFiles(), new MineHubProperties(root)), states, logs,
                mock(InstanceReferences.class), new MineHubProperties(root));
        Path existing = Files.createDirectories(root.resolve("instances/1"));
        Path marker = Files.writeString(existing.resolve("world.dat"), "existing");
        Path coreFile = Files.writeString(root.resolve("core.jar"), "core");
        CoreEntity core = CoreEntity.builder().id(2L).fileName("core.jar").build();
        when(cores.requireCore(2L)).thenReturn(core);
        when(cores.getFile(core)).thenReturn(coreFile);
        when(runtimes.selectById(3L)).thenReturn(JavaRuntimeEntity.builder().id(3L).javaPath("java").majorVersion(21).build());

        try (var ids = mockStatic(IdWorker.class)) {
            ids.when(IdWorker::getId).thenReturn(1L);
            assertThrows(FileAlreadyExistsException.class,
                    () -> service.create(new InstanceCreateDTO("主服", 2L, 3L, 25565, null, null, null, null, null, null, null, null)));
        }
        assertEquals("existing", Files.readString(marker));
        verify(mapper, never()).insert(any(InstanceEntity.class));
    }
}
