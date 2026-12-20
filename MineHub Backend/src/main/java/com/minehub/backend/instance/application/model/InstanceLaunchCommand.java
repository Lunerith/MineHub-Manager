package com.minehub.backend.instance.application.model;

import java.nio.file.Path;
import java.util.List;

/**
 * 保存实例目录和服务端启动参数
 *
 * @param directory 实例目录
 * @param command   启动参数
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public record InstanceLaunchCommand(Path directory, List<String> command) { }
