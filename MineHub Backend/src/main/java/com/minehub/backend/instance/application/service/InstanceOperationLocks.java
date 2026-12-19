package com.minehub.backend.instance.application.service;

import org.springframework.stereotype.Component;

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

    /** 创建固定数量的锁, 避免随实例数量持续增长 */
    public InstanceOperationLocks() { Arrays.setAll(locks, index -> new Object()); }

    /**
     * 获取指定实例对应的协调锁
     *
     * @param id 实例 ID
     */
    public Object forInstance(Long id) { return locks[Math.floorMod(Long.hashCode(id), LOCK_COUNT)]; }
}
