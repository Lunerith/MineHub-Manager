package com.minehub.backend.user.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.minehub.backend.user.infrastructure.persistence.entity.UserEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户数据访问接口
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {}