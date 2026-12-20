package com.minehub.backend.instance.infrastructure.process;

import java.io.IOException;

/**
 * 表示首次连接超时但已确认的进程仍在等待重连
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public final class AgentConnectionPendingException extends IOException {

    /** 创建等待重连异常 */
    public AgentConnectionPendingException() { super("实例 Agent 连接超时, 正在重试"); }
}
