package com.minehub.backend.backup.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.minehub.backend.backup.infrastructure.persistence.entity.BackupTaskEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 访问备份任务记录
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Mapper
public interface BackupTaskMapper extends BaseMapper<BackupTaskEntity> {}
