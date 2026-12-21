package com.minehub.backend.instance.application.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.utils.FileUtils;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.instance.infrastructure.persistence.InstanceReferences;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.instance.application.assembler.InstanceAssembler;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import com.minehub.backend.instance.infrastructure.enums.InstanceState;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.persistence.mapper.InstanceMapper;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.instance.infrastructure.utils.InstanceSettings;
import com.minehub.backend.instance.interfaces.dto.InstanceCreateDTO;
import com.minehub.backend.instance.interfaces.dto.InstanceUpdateDTO;
import com.minehub.backend.instance.interfaces.vo.InstanceVO;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 管理服务器实例的创建, 查询, 修改和删除
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class InstanceService {

    private final InstanceMapper instanceMapper;          // 实例数据访问
    private final CoreService coreService;                // 核心记录和文件校验
    private final JavaRuntimeMapper runtimeMapper;        // Java 运行环境数据访问
    private final JavaRuntimeInstaller installer;         // Java 运行环境文件校验
    private final InstanceConfigFiles configFiles;        // 实例配置文件读写
    private final AgentSessionService processService;      // 实例进程状态
    private final InstanceOperationLocks operationLocks;    // 实例操作协调
    private final InstanceRunProtection runProtection;    // 运行标记保护
    private final InstanceStateService stateService;      // 实例运行状态
    private final InstanceLogService logService;          // 实例日志缓存
    private final InstanceReferences instanceReferences;    // 协调实例资源引用
    private final MineHubProperties mineHubProperties;    // 项目配置

    /** 获取全部实例, 按创建时间倒序 */
    public List<InstanceVO> getList() {
        List<InstanceEntity> entities = instanceMapper.selectList(Wrappers.<InstanceEntity>lambdaQuery()
                .orderByDesc(InstanceEntity::getCreateTime, InstanceEntity::getId));
        Map<Long, InstanceState> states = stateService.getStates(entities.stream().map(InstanceEntity::getId).toList());
        return entities.stream()
                .map(entity -> InstanceAssembler.toVO(entity, states.get(entity.getId())))
                .toList();
    }

    /**
     * 获取实例详情
     *
     * @param id 实例 ID
     * @return   实例信息
     */
    public InstanceVO getDetail(Long id) { return InstanceAssembler.toVO(requireInstance(id), stateService.getState(id)); }

    /**
     * 创建实例并复制选定的核心文件
     *
     * @param dto          实例创建请求
     * @return             创建后的实例信息
     * @throws IOException 目录或文件操作失败
     */
    public synchronized InstanceVO create(InstanceCreateDTO dto) throws IOException {
        synchronized (instanceReferences) {
            String name = dto.name();
            if (nameExists(name)) throw new BusinessException(ResultCode.CONFLICT, "实例名称已存在");

            // 校验核心文件与 Java 运行环境仍然可用
            CoreEntity core = coreService.requireCore(dto.coreId());
            Path source = coreService.getFile(core);
            JavaRuntimeEntity runtime = runtimeMapper.selectById(dto.javaId());
            if (runtime == null) throw new BusinessException(ResultCode.NOT_FOUND, "Java 运行环境不存在");
            Path root = mineHubProperties.getDataDirectory();
            installer.resolveDirectory(root, runtime.getJavaPath(), runtime.getMajorVersion());

            // 目录以实例 ID 命名, 后续改名不影响文件位置
            long id = IdWorker.getId();
            Path directory = root.resolve(InstanceConstants.DIRECTORY).resolve(Long.toString(id));

            PathUtils.createDirectories(root, directory.getParent());
            Files.createDirectory(directory);
            try {
                Files.copy(source, directory.resolve(core.getFileName()));

                InstanceEntity entity = InstanceEntity.builder()
                        .id(id)
                        .name(name)
                        .coreId(core.getId())
                        .javaId(runtime.getId())
                        .port(dto.port())
                        .gameMode(dto.gameMode())
                        .difficulty(dto.difficulty())
                        .whiteList(dto.whiteList())
                        .onlineMode(dto.onlineMode())
                        .initialMemory(dto.initialMemory())
                        .maxMemory(dto.maxMemory())
                        .maxPlayers(dto.maxPlayers())
                        .remark(dto.remark())
                        .build();
                configFiles.initializeIfAbsent(directory, entity);
                configFiles.writeSettings(directory, entity);
                if (instanceMapper.insert(entity) != 1) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "实例信息保存失败");
                stateService.initialize(id);
                return InstanceAssembler.toVO(entity, InstanceState.STOPPED);
            } catch (IOException | RuntimeException exception) {
                FileUtils.cleanupDirectory(directory, exception);

                // 并发创建同名实例时由唯一约束兜底
                if (exception instanceof DataAccessException && nameExists(name)) {
                    throw new BusinessException(ResultCode.CONFLICT, "实例名称已存在");
                }
                throw exception;
            }
        }
    }

    /**
     * 更新实例信息并同步服务端配置与 JVM 参数
     *
     * @param id           实例 ID
     * @param dto          实例更新请求
     * @return             更新后的实例信息
     * @throws IOException 配置文件写入失败
     */
    public InstanceVO update(Long id, InstanceUpdateDTO dto) throws IOException {
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            InstanceEntity entity = requireInstance(id);
            String name = dto.name();
            if (!name.equals(entity.getName()) && nameExists(name)) {
                throw new BusinessException(ResultCode.CONFLICT, "实例名称已存在");
            }

            InstanceEntity updatedEntity = entity.toBuilder().name(name).port(dto.port()).remark(dto.remark()).build();
            if (dto.gameMode() != null) updatedEntity.setGameMode(dto.gameMode());
            if (dto.difficulty() != null) updatedEntity.setDifficulty(dto.difficulty());
            if (dto.whiteList() != null) updatedEntity.setWhiteList(dto.whiteList());
            if (dto.onlineMode() != null) updatedEntity.setOnlineMode(dto.onlineMode());
            if (dto.initialMemory() != null) updatedEntity.setInitialMemory(dto.initialMemory());
            if (dto.maxMemory() != null) updatedEntity.setMaxMemory(dto.maxMemory());
            if (dto.maxPlayers() != null) updatedEntity.setMaxPlayers(dto.maxPlayers());
            InstanceSettings.validate(updatedEntity);
            Path directory = configFiles.resolveDirectory(mineHubProperties.getDataDirectory(), id);
            byte[] snapshot = configFiles.readPropertiesBytes(directory);
            byte[] jvmSnapshot = configFiles.readJvmArguments(directory);
            try {
                configFiles.writeSettings(directory, updatedEntity);
                int updated = instanceMapper.update(null, Wrappers.<InstanceEntity>lambdaUpdate()
                        .eq(InstanceEntity::getId, id)
                        .eq(InstanceEntity::getName, entity.getName())
                        .set(InstanceEntity::getName, name)
                        .set(InstanceEntity::getPort, dto.port())
                        .set(InstanceEntity::getGameMode, updatedEntity.getGameMode())
                        .set(InstanceEntity::getDifficulty, updatedEntity.getDifficulty())
                        .set(InstanceEntity::getWhiteList, updatedEntity.getWhiteList())
                        .set(InstanceEntity::getOnlineMode, updatedEntity.getOnlineMode())
                        .set(InstanceEntity::getInitialMemory, updatedEntity.getInitialMemory())
                        .set(InstanceEntity::getMaxMemory, updatedEntity.getMaxMemory())
                        .set(InstanceEntity::getMaxPlayers, updatedEntity.getMaxPlayers())
                        .set(InstanceEntity::getRemark, dto.remark())
                        .set(InstanceEntity::getUpdateTime, LocalDateTime.now()));
                if (updated != 1) throw new BusinessException(ResultCode.CONFLICT, "实例信息已发生变化");
            } catch (IOException | RuntimeException exception) {
                configFiles.restoreProperties(directory, snapshot, exception);
                configFiles.restoreJvmArguments(directory, jvmSnapshot, exception);
                if (exception instanceof DataAccessException && nameExists(name)) {
                    throw new BusinessException(ResultCode.CONFLICT, "实例名称已存在");
                }
                throw exception;
            }
            entity = updatedEntity;
            return InstanceAssembler.toVO(entity, stateService.getState(id));
        }
    }

    /**
     * 暂存实例目录, 数据库删除失败时恢复原目录
     *
     * @param id           实例 ID
     * @throws IOException 目录操作失败
     */
    public void delete(Long id) throws IOException {
        synchronized (operationLocks.forInstance(id)) {
            operationLocks.requireAvailable(id);
            InstanceEntity entity = requireInstance(id);
            InstanceState state = stateService.getState(id);
            if ((state != InstanceState.STOPPED && state != InstanceState.ERROR) || processService.isRunning(id)) {
                throw new BusinessException(ResultCode.CONFLICT, "实例运行中, 请先停止");
            }
            runProtection.requireInactive(id);

            Path root = mineHubProperties.getDataDirectory();
            Path directory = root.resolve(InstanceConstants.DIRECTORY).resolve(Long.toString(entity.getId()));
            Path temporary = directory.resolveSibling(".delete-" + UUID.randomUUID());
            boolean present = Files.exists(directory, LinkOption.NOFOLLOW_LINKS);

            if (present) {
                PathUtils.createDirectories(root, directory);
                FileUtils.moveDirectory(directory, temporary);
            }
            try {
                if (instanceMapper.deleteById(id) != 1) throw new BusinessException(ResultCode.CONFLICT, "实例信息已发生变化");
            } catch (RuntimeException exception) {
                if (present) FileUtils.restore(temporary, directory, exception);
                throw exception;
            }
            stateService.remove(id);
            logService.remove(id);

            // 删除记录后仅清理本次暂存的目录
            if (present) {
                try { FileUtils.deleteDirectory(temporary); }
                catch (IOException exception) { throw new IOException("实例记录已删除, 暂存目录清理失败: " + temporary, exception); }
            }
        }
    }

    /**
     * 检查实例名称是否已被占用
     *
     * @param name 实例名称
     */
    private boolean nameExists(String name) {
        return instanceMapper.exists(Wrappers.<InstanceEntity>lambdaQuery().eq(InstanceEntity::getName, name));
    }

    /**
     * 获取实例记录并统一处理不存在的情况
     *
     * @param id 实例 ID
     * @return   实例记录
     */
    private InstanceEntity requireInstance(Long id) {
        InstanceEntity entity = instanceMapper.selectById(id);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "实例不存在");
        return entity;
    }
}
