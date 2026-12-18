package com.minehub.backend.java.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * Java 运行环境数据访问接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Mapper
public interface JavaRuntimeMapper extends BaseMapper<JavaRuntimeEntity> {}