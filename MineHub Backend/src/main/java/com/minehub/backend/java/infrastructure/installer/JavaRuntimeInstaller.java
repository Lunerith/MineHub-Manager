package com.minehub.backend.java.infrastructure.installer;

import com.minehub.backend.common.application.service.NetworkService;
import com.minehub.backend.common.infrastructure.enums.ArchiveFormat;
import com.minehub.backend.common.infrastructure.enums.OperatingPlatform;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.utils.ArchiveUtils;
import com.minehub.backend.common.infrastructure.utils.FileUtils;
import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.java.infrastructure.constants.JavaRuntimeConstants;
import com.minehub.backend.java.interfaces.vo.AdoptiumBinaryVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumPackageVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * 下载并验证 Java 运行环境, 验证通过后移动到安装目录
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Component
@RequiredArgsConstructor
public class JavaRuntimeInstaller {

    private static final int VERIFY_TIMEOUT_SECONDS = 15;  // Java 进程验证超时时间, 单位为秒

    private final NetworkService networkService;           // 运行环境压缩包下载

    /**
     * 在安装目录旁完成下载和验证, 仅发布完整的运行环境
     *
     * @param binary          已校验的运行环境构建
     * @param targetDirectory 本次安装的目标目录
     * @return 安装后的 Java 可执行文件路径
     */
    public Path install(AdoptiumBinaryVO binary, Path targetDirectory) throws IOException {
        AdoptiumPackageVO packageInfo = binary.packageInfo();
        OperatingPlatform platform = OperatingPlatform.fromCode(binary.os());
        if (platform == null) throw new IOException("Java 运行环境平台无效");
        Path workDirectory = Files.createTempDirectory(targetDirectory.getParent(), ".install-");
        try {
            ArchiveFormat format = platform == OperatingPlatform.WINDOWS ? ArchiveFormat.ZIP : ArchiveFormat.TAR_GZ;
            Path archive = workDirectory.resolve("runtime" + format.getExtension());
            Path extracted = workDirectory.resolve("extracted");
            networkService.download(packageInfo.link(), archive, packageInfo.checksum());
            ArchiveUtils.extract(archive, extracted);

            Path javaFile = findJava(extracted, platform);
            verifyJava(javaFile);
            Path installedJava = targetDirectory.resolve(extracted.relativize(javaFile));
            FileUtils.moveDirectory(extracted, targetDirectory);
            return installedJava;
        } finally {
            try { FileUtils.deleteDirectory(workDirectory); }
            catch (IOException | RuntimeException exception) { log.warn("清理 Java 下载临时目录失败, 目录: {}", workDirectory, exception); }
        }
    }

    /**
     * 仅允许从已登记的 Java 可执行文件定位本项目创建的独立安装目录
     *
     * @param root         数据根目录
     * @param javaPath     已登记的相对路径
     * @param majorVersion 已登记的 Java 大版本
     * @throws IOException 真实路径解析失败
     */
    public Path resolveDirectory(Path root, String javaPath, int majorVersion) throws IOException {
        Path relative;
        try { relative = Path.of(javaPath); }
        catch (InvalidPathException exception) { throw new BusinessException(ResultCode.BAD_REQUEST, "Java 运行环境路径无效"); }

        if (relative.getRoot() != null || !relative.equals(relative.normalize()) || relative.getNameCount() < 4
                || !relative.startsWith(JavaRuntimeConstants.DIRECTORY)
                || !isInstallDirectory(relative.getName(1).toString(), majorVersion)
                || (!relative.endsWith("bin/java") && !relative.endsWith("bin/java.exe"))) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Java 运行环境路径无效");
        }

        // 目录层级由下载流程固定, 不依赖压缩包内的顶层目录名称
        Path runtimes = root.resolve(JavaRuntimeConstants.DIRECTORY);
        Path directory = runtimes.resolve(relative.getName(1));
        Path executable = root.resolve(relative);
        if (!Files.isDirectory(runtimes, LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(executable)
                || !directory.toRealPath().equals(root.toRealPath().resolve(relative.subpath(0, 2)))
                || !PathUtils.contains(directory, executable)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Java 运行环境文件不存在或路径无效");
        }
        return directory;
    }

    /**
     * 校验安装时生成的版本前缀及完整 UUID
     *
     * @param name         目录名称
     * @param majorVersion Java 大版本
     */
    private boolean isInstallDirectory(String name, int majorVersion) {
        String prefix = JavaRuntimeConstants.INSTALL_PREFIX + majorVersion + "-";
        if (!name.startsWith(prefix)) return false;
        String id = name.substring(prefix.length());
        try { return UUID.fromString(id).toString().equals(id); }
        catch (IllegalArgumentException exception) { return false; }
    }

    /**
     * 在解压目录中查找 Java 可执行文件
     *
     * @param directory 解压目录
     * @param platform  操作系统
     * @return          Java 可执行文件路径
     * @throws IOException 文件不存在或路径无效
     */
    private Path findJava(Path directory, OperatingPlatform platform) throws IOException {
        String executable = platform == OperatingPlatform.WINDOWS ? "java.exe" : "java";
        List<Path> candidates;

        try (Stream<Path> paths = Files.walk(directory)) {
            candidates = paths
                    .filter(path -> path.getFileName().toString().equals(executable))
                    .filter(path -> path.getParent() != null)
                    .filter(path -> "bin".equals(path.getParent().getFileName().toString()))
                    .filter(Files::isRegularFile)
                    .toList();
        }

        if (candidates.size() != 1) {
            throw new IOException("无法确定 Java 可执行文件");
        }

        Path javaFile = candidates.getFirst();
        if (!PathUtils.contains(directory, javaFile)) {
            throw new IOException("Java 可执行文件路径超出解压目录");
        }

        return javaFile;
    }

    /**
     * 验证 Java 可执行文件
     *
     * @param javaFile Java 可执行文件
     * @throws IOException 启动失败或验证超时
     */
    void verifyJava(Path javaFile) throws IOException {
        Process process = new ProcessBuilder(javaFile.toString(), "-version")
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();

        try {
            if (!process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("验证 Java 运行环境超时");
            }

            if (process.exitValue() != 0) throw new IOException("Java 运行环境验证失败");
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Java 运行环境验证被中断", exception);
        }
    }
}
