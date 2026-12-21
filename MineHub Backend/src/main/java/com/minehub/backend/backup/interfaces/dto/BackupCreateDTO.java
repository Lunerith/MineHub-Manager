package com.minehub.backend.backup.interfaces.dto;

import jakarta.validation.constraints.Size;

/**
 * 接收备份备注
 *
 * @param remark 备份备注
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record BackupCreateDTO(@Size(max = 500) String remark) {}
