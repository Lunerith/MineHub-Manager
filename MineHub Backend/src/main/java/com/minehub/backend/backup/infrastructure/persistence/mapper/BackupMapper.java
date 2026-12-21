package com.minehub.backend.backup.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 访问备份记录
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Mapper
public interface BackupMapper extends BaseMapper<BackupEntity> {}
