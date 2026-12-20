package com.minehub.backend.instance.infrastructure.process.model;

import com.minehub.backend.instance.infrastructure.enums.RunInspectionStatus;
import com.minehub.backend.instance.infrastructure.process.AgentConnection;

/**
 * 保存运行检查状态和认证连接
 *
 * @param status     检查状态
 * @param connection 已认证连接
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public record RunInspection(RunInspectionStatus status, AgentConnection connection) { }
