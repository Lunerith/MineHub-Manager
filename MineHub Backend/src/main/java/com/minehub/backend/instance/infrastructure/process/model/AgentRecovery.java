package com.minehub.backend.instance.infrastructure.process.model;

import com.minehub.backend.instance.infrastructure.enums.RunInspectionStatus;

/**
 * 保存恢复检查结果及就绪状态
 *
 * @param status 检查状态
 * @param ready  服务端是否就绪
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public record AgentRecovery(RunInspectionStatus status, boolean ready) { }
