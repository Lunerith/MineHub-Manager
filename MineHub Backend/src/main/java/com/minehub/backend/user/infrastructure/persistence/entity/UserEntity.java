package com.minehub.backend.user.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.minehub.backend.common.infrastructure.entity.BaseEntity;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.time.LocalDateTime;

/**
 * 用户持久化实体
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@Setter
@NoArgsConstructor
@TableName("SYS_USER")
@SuperBuilder(toBuilder = true)
public class UserEntity extends BaseEntity {

    // 登录账号
    private String username;

    // 密码
    private String password;

    // 用户昵称
    private String nickname;

    // 最近登录时间
    private LocalDateTime lastLoginTime;
}
