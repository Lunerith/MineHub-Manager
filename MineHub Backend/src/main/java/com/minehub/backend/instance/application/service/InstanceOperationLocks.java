package com.minehub.backend.instance.application.service;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import com.minehub.backend.common.application.port.MaintenanceGuard;

import java.util.Arrays;

/**
 * 协调同一实例的启停, 删除和配置操作
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
public class InstanceOperationLocks {

    private static final int LOCK_COUNT = 64;
    private final Object[] locks = new Object[LOCK_COUNT];
    private ObjectProvider<MaintenanceGuard> maintenanceGuards;

    /** 创建固定数量的锁, 避免随实例数量持续增长 */
    public InstanceOperationLocks() { Arrays.setAll(locks, index -> new Object()); }

    /**
     * 接入独立维护模块的占用检查
     *
     * @param guards 维护检查入口
     */
    @Autowired
    public void setMaintenanceGuards(ObjectProvider<MaintenanceGuard> guards) { this.maintenanceGuards = guards; }

    /**
     * 在实例变更前检查持久化维护任务
     *
     * @param id 实例 ID
     */
    public void requireAvailable(Long id) {
        if (maintenanceGuards != null) maintenanceGuards.orderedStream().forEach(guard -> guard.requireInstanceAvailable(id));
    }

    /**
     * 获取指定实例对应的协调锁
     *
     * @param id 实例 ID
     */
    public Object forInstance(Long id) { return locks[Math.floorMod(Long.hashCode(id), LOCK_COUNT)]; }
}
