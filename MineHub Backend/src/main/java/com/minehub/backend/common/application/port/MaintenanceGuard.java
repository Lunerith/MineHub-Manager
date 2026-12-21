package com.minehub.backend.common.application.port;

/**
 * 为跨模块维护任务提供实例占用和资源引用检查
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public interface MaintenanceGuard {

    /**
     * 检查实例是否允许文件变更
     *
     * @param id 实例 ID
     */
    void requireInstanceAvailable(Long id);

    /**
     * 检查核心是否被维护记录引用
     *
     * @param id 核心 ID
     */
    void requireCoreUnused(Long id);

    /**
     * 检查 Java 是否被维护记录引用
     *
     * @param id Java ID
     */
    void requireRuntimeUnused(Long id);
}
