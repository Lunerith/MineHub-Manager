package com.minehub.backend.instance.interfaces.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/**
 * 确认用户已核实实例原进程退出
 *
 * @param confirmed 是否已核实原进程退出
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public record InstanceStoppedConfirmationDTO(@NotNull @AssertTrue Boolean confirmed) { }
