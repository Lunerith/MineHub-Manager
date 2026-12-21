package com.minehub.backend;

import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.service.InstanceConfigService;
import com.minehub.backend.instance.application.service.InstanceOperationLocks;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.instance.interfaces.dto.PropertiesUpdateDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证实例配置并发更新时保留各请求的修改
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class InstanceConfigServiceTests {

    @TempDir
    Path dataDirectory;

    /** 验证并发合并更新不会丢失配置 */
    @Test
    void preservesConcurrentPropertyUpdates() throws Exception {
        InstanceMapper mapper = mock(InstanceMapper.class);
        when(mapper.selectById(1L)).thenReturn(InstanceEntity.builder().id(1L).name("主服").port(25565).build());
        InstanceConfigFiles files = spy(new InstanceConfigFiles());
        InstanceOperationLocks locks = new InstanceOperationLocks();
        InstanceConfigService service = new InstanceConfigService(locks, mapper, files, new MineHubProperties(dataDirectory));
        Path directory = files.resolveDirectory(dataDirectory, 1L);
        files.initializeIfAbsent(directory, InstanceEntity.builder().name("主服").port(25565).build());
        when(mapper.update(isNull(InstanceEntity.class), org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<InstanceEntity>>any())).thenReturn(1);

        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        doAnswer(invocation -> {
            Object values = invocation.callRealMethod();
            if (first.compareAndSet(true, false)) {
                reading.countDown();
                assertTrue(proceed.await(3, TimeUnit.SECONDS));
            }
            return values;
        }).when(files).readProperties(directory);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = executor.submit(() -> service.updateProperties(1L, new PropertiesUpdateDTO(Map.of("difficulty", "hard"))));
            assertTrue(reading.await(3, TimeUnit.SECONDS));
            CountDownLatch secondStarted = new CountDownLatch(1);
            var two = executor.submit(() -> {
                secondStarted.countDown();
                return service.updateProperties(1L, new PropertiesUpdateDTO(Map.of("gamemode", "creative")));
            });
            try {
                assertTrue(secondStarted.await(3, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> two.get(200, TimeUnit.MILLISECONDS));
            } finally { proceed.countDown(); }
            one.get(3, TimeUnit.SECONDS);
            two.get(3, TimeUnit.SECONDS);
        }
        Map<String, String> result = files.readProperties(directory);
        assertEquals("hard", result.get("difficulty"));
        assertEquals("creative", result.get("gamemode"));
    }
}
