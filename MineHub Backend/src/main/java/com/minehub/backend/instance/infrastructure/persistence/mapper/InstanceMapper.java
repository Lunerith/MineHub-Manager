package com.minehub.backend.instance.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.minehub.backend.instance.infrastructure.persistence.entity.InstanceEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 服务器实例数据访问接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Mapper
public interface InstanceMapper extends BaseMapper<InstanceEntity> {}
