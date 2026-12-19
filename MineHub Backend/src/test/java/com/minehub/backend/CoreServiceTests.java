package com.minehub.backend;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.core.infrastructure.persistence.mapper.CoreMapper;
import com.minehub.backend.core.interfaces.dto.CoreUpdateDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.springframework.test.util.ReflectionTestUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 验证核心信息编辑和文件恢复
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

class CoreServiceTests {

    /** 初始化实体映射信息 */
    @BeforeAll
    static void initializeTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CoreEntity.class);
    }

    @TempDir
    Path directory;
    CoreMapper mapper;
    CoreService service;
    Path file;

    /** 创建隔离的核心文件和记录 */
    @BeforeEach
    void setUp() throws IOException {
        file = directory.resolve("cores/paper/original.jar");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "test");
        mapper = mock(CoreMapper.class);
        service = new CoreService(mock(InstanceReferences.class), new MineHubProperties(directory));
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        CoreEntity entity = CoreEntity.builder().id(1L).fileName("original.jar")
                .filePath(directory.relativize(file).toString()).build();
        when(mapper.selectById(1L)).thenReturn(entity);
    }

    /** 验证文件名和备注同步更新 */
    @Test
    void renamesAndUpdatesRemark() throws IOException {
        when(mapper.update(isNull(), any())).thenReturn(1);
        var result = service.update(1L, new CoreUpdateDTO("renamed.jar", "测试"));
        assertEquals("renamed.jar", result.fileName());
        assertEquals("测试", result.remark());
        assertFalse(Files.exists(file));
        assertEquals("test", Files.readString(file.resolveSibling("renamed.jar")));
    }

    /** 验证更新失败后恢复文件 */
    @Test
    void restoresFileWhenDatabaseUpdateFails() {
        when(mapper.update(isNull(), any())).thenThrow(new IllegalStateException("database failure"));
        assertThrows(IllegalStateException.class, () -> service.update(1L, new CoreUpdateDTO("renamed.jar", null)));
        assertTrue(Files.exists(file));
        assertFalse(Files.exists(file.resolveSibling("renamed.jar")));
    }

    /** 验证同名文件不会覆盖 */
    @Test
    void rejectsExistingFile() throws IOException {
        Path target = file.resolveSibling("other.jar");
        Files.writeString(target, "other");
        assertThrows(BusinessException.class, () -> service.update(1L, new CoreUpdateDTO("other.jar", null)));
        assertEquals("test", Files.readString(file));
        assertEquals("other", Files.readString(target));
        verify(mapper, never()).update(any(), any());
    }

    /** 验证文件名不能越界 */
    @Test
    void rejectsPathTraversal() {
        assertThrows(BusinessException.class, () -> service.update(1L, new CoreUpdateDTO("../other.jar", null)));
        verifyNoInteractions(mapper);
    }

    /**
     * 验证保留名称和控制字符会在访问数据库前被拒绝
     *
     * @param name 文件名
     */
    @ParameterizedTest
    @ValueSource(strings = {"CON.jar", "lpt1.jar", "a\nb\n.jar", "a.jar.", "test.exe"})
    void rejectsInvalidNames(String name) {
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.update(1L, new CoreUpdateDTO(name, null))).getCode());
        verifyNoInteractions(mapper);
    }

    /** 验证数据库未命中原路径时恢复文件 */
    @Test
    void restoresFileOnConflict() {
        when(mapper.update(isNull(), any())).thenReturn(0);
        assertEquals(409, assertThrows(BusinessException.class,
                () -> service.update(1L, new CoreUpdateDTO("renamed.jar", null))).getCode());
        assertTrue(Files.exists(file));
        assertFalse(Files.exists(file.resolveSibling("renamed.jar")));
    }

    /** 验证核心详情和不存在的核心 */
    @Test
    void getsCoreDetail() {
        assertEquals("original.jar", service.getDetail(1L).fileName());
        assertThrows(BusinessException.class, () -> service.getDetail(2L));
    }

    /** 验证删除核心记录和文件 */
    @Test
    void deletesCoreAndFile() throws IOException {
        when(mapper.delete(ArgumentMatchers.<Wrapper<CoreEntity>>any())).thenReturn(1);
        service.delete(1L);
        assertFalse(Files.exists(file));
        try (var files = Files.list(file.getParent())) { assertEquals(0, files.count()); }
    }

    /** 验证删除记录失败时恢复文件 */
    @Test
    void restoresFileWhenDatabaseDeleteFails() throws IOException {
        when(mapper.delete(ArgumentMatchers.<Wrapper<CoreEntity>>any())).thenThrow(new IllegalStateException("database failure"));
        assertThrows(IllegalStateException.class, () -> service.delete(1L));
        assertEquals("test", Files.readString(file));
        try (var files = Files.list(file.getParent())) { assertEquals(1, files.count()); }
    }

    /** 验证文件缺失时保留核心记录 */
    @Test
    void preservesRecordWhenFileIsMissing() throws IOException {
        Files.delete(file);
        assertThrows(BusinessException.class, () -> service.delete(1L));
        verify(mapper, never()).delete(ArgumentMatchers.<Wrapper<CoreEntity>>any());
    }
}
