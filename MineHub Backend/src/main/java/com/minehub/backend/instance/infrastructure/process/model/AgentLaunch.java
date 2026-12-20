package com.minehub.backend.instance.infrastructure.process.model;



/**
 * 保存新进程及其运行标识
 *
 * @param runId   运行标识
 * @param process 新建的游戏进程
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public record AgentLaunch(String runId, Process process) { }
