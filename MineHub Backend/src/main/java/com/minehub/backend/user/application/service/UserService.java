package com.minehub.backend.user.application.service;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.infrastructure.security.PasswordHasher;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.user.application.assembler.UserAssembler;
import com.minehub.backend.user.infrastructure.persistence.entity.UserEntity;
import com.minehub.backend.user.infrastructure.persistence.mapper.UserMapper;
import com.minehub.backend.user.interfaces.dto.UserCreateDTO;
import com.minehub.backend.user.interfaces.dto.UserUpdateDTO;
import com.minehub.backend.user.interfaces.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 提供用户相关业务服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class UserService extends ServiceImpl<UserMapper, UserEntity> {

    private final PasswordHasher passwordHasher;

    /**
     * 创建用户
     *
     * @param dto   创建用户请求参数
     * @return      用户响应数据
     */
    public UserVO create(UserCreateDTO dto) {
        boolean exists = lambdaQuery().eq(UserEntity::getUsername, dto.username()).exists();
        if (exists) throw new BusinessException(ResultCode.CONFLICT, "当前账号已存在");

        String passwordHash = passwordHasher.encode(dto.password());
        UserEntity entity = UserAssembler.toEntity(dto, passwordHash);

        boolean saved = save(entity);
        if (!saved) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "账号创建失败");

        return UserAssembler.toVO(entity);
    }

    /**
     * 获取当前用户信息
     *
     * @return 当前用户信息
     */
    public UserVO getCurrentUser() {
        Long userId = StpUtil.getLoginIdAsLong();

        UserEntity entity = getById(userId);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "当前账号不存在");

        return UserAssembler.toVO(entity);
    }

    /**
     * 更新当前用户信息
     *
     * @param dto   更新用户请求参数
     * @return      更新后的用户信息
     */
    public UserVO updateCurrentUser(UserUpdateDTO dto) {
        Long userId = StpUtil.getLoginIdAsLong();

        UserEntity entity = getById(userId);
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "当前账号不存在");

        entity.setNickname(dto.nickname());
        boolean updated = updateById(entity);

        if (!updated) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "用户信息更新失败");
        return UserAssembler.toVO(entity);
    }

}
