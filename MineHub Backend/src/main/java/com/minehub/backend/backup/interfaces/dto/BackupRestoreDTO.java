package com.minehub.backend.backup.interfaces.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/**
 * 接收完整替换实例的恢复请求
 *
 * @param backupId  备份 ID
 * @param confirmed 是否确认替换
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record BackupRestoreDTO(@NotNull Long backupId, @NotNull @AssertTrue Boolean confirmed) {}
