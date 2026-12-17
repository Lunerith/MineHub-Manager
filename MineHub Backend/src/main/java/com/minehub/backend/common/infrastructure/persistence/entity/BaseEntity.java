package com.minehub.backend.common.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.time.LocalDateTime;

/**
 * 基础实体类
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@NoArgsConstructor
@SuperBuilder(toBuilder = true)
public class BaseEntity {

    // 主键
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    // 创建时间
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    // 更新时间
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
