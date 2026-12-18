package com.minehub.backend.core.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.minehub.backend.core.infrastructure.persistence.entity.CoreEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 核心数据访问接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Mapper
public interface CoreMapper extends BaseMapper<CoreEntity> {}