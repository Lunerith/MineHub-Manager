package com.minehub.backend.instance.infrastructure.process.model;

import java.time.Instant;

/**
 * 保存一次运行的进程身份
 *
 * @param runId 运行标识
 * @param pid   进程 ID
 * @param start 进程启动时间
 * @param port  Agent 监听端口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public record RunInformation(String runId, long pid, Instant start, int port) { }
