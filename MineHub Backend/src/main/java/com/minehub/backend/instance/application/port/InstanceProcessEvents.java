package com.minehub.backend.instance.application.port;

/**
 * 接收实例进程连接与身份变化
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public interface InstanceProcessEvents {

    /**
     * 标记连接中断
     *
     * @param instanceId 实例 ID
     */
    void markConnectionError(Long instanceId);

    /**
     * 标记身份无法确认
     *
     * @param instanceId 实例 ID
     */
    void markIdentityUnconfirmed(Long instanceId);

    /**
     * 认证重连后恢复状态
     *
     * @param instanceId 实例 ID
     * @param ready      服务端是否就绪
     */
    void restoreConnection(Long instanceId, boolean ready);

    /**
     * 服务端输出就绪标记时更新状态
     *
     * @param instanceId 实例 ID
     */
    void markReady(Long instanceId);

    /**
     * 判断实例是否正在停止
     *
     * @param instanceId 实例 ID
     */
    boolean isStopping(Long instanceId);

    /**
     * 判断实例是否处于连接异常状态
     *
     * @param instanceId 实例 ID
     */
    boolean isConnectionError(Long instanceId);
}
