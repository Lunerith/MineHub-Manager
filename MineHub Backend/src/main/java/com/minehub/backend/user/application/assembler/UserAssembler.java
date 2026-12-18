package com.minehub.backend.user.application.assembler;

import com.minehub.backend.user.infrastructure.persistence.entity.UserEntity;
import com.minehub.backend.user.interfaces.dto.UserCreateDTO;
import com.minehub.backend.user.interfaces.vo.UserVO;
import lombok.experimental.UtilityClass;

/**
 * 负责用户对象之间的转换
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class UserAssembler {

    /**
     * 将创建用户请求转换为用户实体
     *
     * @param request      创建用户请求参数
     * @param passwordHash 密码哈希
     * @return 用户实体
     */
    public UserEntity toEntity(UserCreateDTO request, String passwordHash) {
        return UserEntity.builder()
                .username(request.username())
                .password(passwordHash)
                .nickname(request.nickname())
                .build();
    }

    /**
     * 将用户实体转换为用户响应
     *
     * @param entity 用户实体
     * @return 用户响应
     */
    public UserVO toVO(UserEntity entity) {
        return UserVO.builder()
                .id(entity.getId())
                .username(entity.getUsername())
                .nickname(entity.getNickname())
                .lastLoginTime(entity.getLastLoginTime())
                .build();
    }
}
