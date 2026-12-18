package com.minehub.backend.java.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.minehub.backend.common.infrastructure.entity.BaseEntity;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * Java 运行环境持久化实体
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@NoArgsConstructor
@TableName("MC_JAVA")
@SuperBuilder(toBuilder = true)
public class JavaRuntimeEntity extends BaseEntity {

    // Java 发行版
    private String vendor;

    // Java 大版本
    private Integer majorVersion;

    // Java 完整版本
    private String version;

    // 操作系统
    private String os;

    // 系统架构
    private String architecture;

    // 运行环境类型
    private String imageType;

    // JVM 实现
    private String jvmImpl;

    // 相对于数据根目录的 Java 可执行文件路径
    private String javaPath;

    // 运行环境备注
    private String remark;
}