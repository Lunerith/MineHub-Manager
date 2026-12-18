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
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 提供用户相关业务服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class UserService extends ServiceImpl<UserMapper, UserEntity> {

    private final PasswordHasher passwordHasher;    // 密码哈希

    /**
     * 创建用户
     *
     * @param dto   创建用户请求参数
     * @return      用户响应数据
     */
    public UserVO create(UserCreateDTO dto) {
        if (usernameExists(dto.username())) throw new BusinessException(ResultCode.CONFLICT, "当前账号已存在");

        // 密码哈希
        String passwordHash = passwordHasher.encode(dto.password());
        UserEntity entity = UserAssembler.toEntity(dto, passwordHash);

        // 保存用户
        try {
            boolean saved = save(entity);
            if (!saved) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "账号创建失败");
        } catch (DataAccessException exception) {

            // 数据库唯一约束处理并发创建同一账号的情况
            if (usernameExists(dto.username())) throw new BusinessException(ResultCode.CONFLICT, "当前账号已存在");
            throw exception;
        }

        // 构建用户响应
        return UserAssembler.toVO(entity);
    }

    /**
     * 检查登录账号是否存在
     *
     * @param username 登录账号
     */
    private boolean usernameExists(String username) {
        return lambdaQuery().eq(UserEntity::getUsername, username).exists();
    }

    /**
     * 按登录账号查找用户
     *
     * @param username 登录账号
     */
    public UserEntity findByUsername(String username) {
        return lambdaQuery().eq(UserEntity::getUsername, username).one();
    }

    /** 查询当前用户并校验账号是否仍然存在 */
    public UserEntity requireCurrentUser() {
        UserEntity entity = getById(StpUtil.getLoginIdAsLong());
        if (entity == null) throw new BusinessException(ResultCode.NOT_FOUND, "当前账号不存在");
        return entity;
    }

    /** 获取当前用户信息 */
    public UserVO getCurrentUser() { return UserAssembler.toVO(requireCurrentUser()); }

    /**
     * 仅在登录校验使用的凭据仍有效时记录登录时间
     *
     * @param entity 已校验密码的用户
     */
    public void recordLogin(UserEntity entity) {
        LocalDateTime now = LocalDateTime.now();
        boolean updated = lambdaUpdate()
                .eq(UserEntity::getId, entity.getId())
                .eq(UserEntity::getPassword, entity.getPassword())
                .set(UserEntity::getLastLoginTime, now)
                .set(UserEntity::getUpdateTime, now)
                .update();
        if (!updated) throw new BusinessException(ResultCode.UNAUTHORIZED, "账号或密码错误");
        entity.setLastLoginTime(now);
    }

    /**
     * 使用原密码哈希校验并发修改
     *
     * @param entity       已校验原密码的用户
     * @param passwordHash 新密码哈希
     */
    public void updatePassword(UserEntity entity, String passwordHash) {
        boolean updated = lambdaUpdate()
                .eq(UserEntity::getId, entity.getId())
                .eq(UserEntity::getPassword, entity.getPassword())
                .set(UserEntity::getPassword, passwordHash)
                .set(UserEntity::getUpdateTime, LocalDateTime.now())
                .update();
        if (!updated) throw new BusinessException(ResultCode.CONFLICT, "密码已发生变化, 请重新登录");
    }

    /**
     * 更新当前用户信息
     *
     * @param dto   更新用户请求参数
     * @return      更新后的用户信息
     */
    public UserVO updateCurrentUser(UserUpdateDTO dto) {
        UserEntity entity = requireCurrentUser();

        // 更新用户昵称
        boolean updated = lambdaUpdate()
                .eq(UserEntity::getId, entity.getId())
                .set(UserEntity::getNickname, dto.nickname())
                .set(UserEntity::getUpdateTime, LocalDateTime.now())
                .update();
        if (!updated) throw new BusinessException(ResultCode.INTERNAL_SERVER_ERROR, "用户信息更新失败");

        // 构建用户响应
        entity.setNickname(dto.nickname());
        return UserAssembler.toVO(entity);
    }

}
