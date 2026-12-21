package com.minehub.backend.instance.application.service;

import com.minehub.backend.common.infrastructure.enums.OperatingPlatform;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.core.application.service.CoreService;
import com.minehub.backend.core.infrastructure.constants.CoreConstants;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import com.minehub.backend.instance.application.model.InstanceLaunchCommand;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import com.minehub.backend.instance.infrastructure.utils.InstanceConfigFiles;
import com.minehub.backend.java.infrastructure.installer.JavaRuntimeInstaller;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.infrastructure.persistence.mapper.JavaRuntimeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * 校验实例运行环境并构建服务端启动命令
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
@RequiredArgsConstructor
public class InstanceLaunchCommandFactory {

    private final CoreService coreService;
    private final JavaRuntimeMapper runtimeMapper;
    private final JavaRuntimeInstaller installer;
    private final InstanceConfigFiles configFiles;
    private final MineHubProperties mineHubProperties;

    /**
     * 校验启动条件并构建启动命令
     *
     * @param instance 实例记录
     * @return         实例目录和启动命令
     * @throws IOException 实例文件读取失败
     */
    public InstanceLaunchCommand prepare(InstanceEntity instance) throws IOException {
        Path root = mineHubProperties.getDataDirectory();
        CoreEntity core = coreService.requireCore(instance.getCoreId());
        JavaRuntimeEntity runtime = runtimeMapper.selectById(instance.getJavaId());
        if (runtime == null) throw new BusinessException(ResultCode.NOT_FOUND, "Java 运行环境不存在");
        if (runtime.getMajorVersion() == null || runtime.getMajorVersion() < 21) {
            throw new BusinessException(ResultCode.CONFLICT, "实例 Agent 需要 Java 21 或更高版本");
        }
        installer.resolveDirectory(root, runtime.getJavaPath(), runtime.getMajorVersion());

        Path directory = configFiles.resolveDirectory(root, instance.getId());
        if (!Files.isRegularFile(directory.resolve(core.getFileName()), LinkOption.NOFOLLOW_LINKS)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "实例核心文件不存在");
        }
        if (!configFiles.readEula(directory)) throw new BusinessException(ResultCode.CONFLICT, "请先同意 EULA");

        // Java 可执行文件路径由运行环境记录固定, 前面已校验目录与文件存在
        Path java = root.resolve(runtime.getJavaPath());
        List<String> command = new ArrayList<>();
        command.add(java.toString());
        configFiles.writeJvmArguments(directory, instance);
        if (CoreConstants.FORGE.equalsIgnoreCase(core.getCoreType())) {
            Path userArgs = directory.resolve("user_jvm_args.txt");
            try {
                Files.readAttributes(userArgs, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!Files.isRegularFile(userArgs, LinkOption.NOFOLLOW_LINKS) || !PathUtils.contains(directory, userArgs)) {
                    throw new BusinessException(ResultCode.CONFLICT, "Forge JVM 参数文件无效");
                }
                command.add("@" + userArgs);
            } catch (NoSuchFileException ignored) { }
            command.add("@" + directory.resolve("minehub-jvm.args"));
            command.add("-Dterminal.jline=false");
            command.add("@" + forgeArguments(directory, core.getVersion()));
        } else {
            command.add("@" + directory.resolve("minehub-jvm.args"));
            command.add("-jar");
            command.add(core.getFileName());
            if (CoreConstants.PAPER.equalsIgnoreCase(core.getCoreType())) command.add("--nojline");
        }
        command.add("nogui");
        return new InstanceLaunchCommand(directory, command);
    }

    /**
     * 查找实例中已安装的 Forge 服务端参数文件
     *
     * @param directory 实例目录
     * @param version   Minecraft 版本
     * @return          当前平台的 Forge 参数文件
     * @throws IOException 目录读取失败
     */
    private Path forgeArguments(Path directory, String version) throws IOException {
        OperatingPlatform platform = OperatingPlatform.fromName(System.getProperty("os.name"));
        if (platform == null || version == null || version.isBlank()) throw new BusinessException(ResultCode.CONFLICT, "Forge 版本或运行平台无效");
        Path forge = directory.resolve("libraries/net/minecraftforge/forge");
        if (!Files.isDirectory(forge, LinkOption.NOFOLLOW_LINKS) || !PathUtils.contains(directory, forge)) {
            throw new BusinessException(ResultCode.CONFLICT, "实例缺少已安装的 Forge 服务端文件");
        }
        String name = platform == OperatingPlatform.WINDOWS ? "win_args.txt" : "unix_args.txt";
        List<Path> candidates;
        try (var entries = Files.list(forge)) {
            candidates = entries.filter(path -> path.getFileName().toString().startsWith(version + "-"))
                    .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .map(path -> path.resolve(name))
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .toList();
        }
        if (candidates.size() != 1 || !PathUtils.contains(directory, candidates.getFirst())) {
            throw new BusinessException(ResultCode.CONFLICT, "Forge 服务端参数文件缺失或不唯一");
        }
        return candidates.getFirst();
    }

}
