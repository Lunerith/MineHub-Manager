package com.minehub.backend.setup.application.service;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.setup.interfaces.vo.SetupStatusVO;
import com.minehub.backend.user.application.service.UserService;
import com.minehub.backend.user.interfaces.dto.UserCreateDTO;
import com.minehub.backend.user.interfaces.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/**
 * 提供系统初始化服务
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Service
@RequiredArgsConstructor
public class SetupService {

    private final UserService userService;  // 用户服务

    /** 查询系统初始化状态 */
    public SetupStatusVO getStatus() { return new SetupStatusVO(userService.count() > 0); }

    /**
     * 初始化管理员账户
     *
     * @param dto 管理员账户参数
     * @return    创建后的管理员信息
     */
    public UserVO initialize(UserCreateDTO dto) {
        checkUninitialized();
        try { return userService.create(dto); }
        catch (DataAccessException exception) {
            // 并发初始化不同用户名时由单账户唯一约束兜底
            checkUninitialized();
            throw exception;
        }
    }

    /** 单账户系统只允许初始化一次 */
    private void checkUninitialized() {
        if (userService.count() > 0) throw new BusinessException(ResultCode.CONFLICT, "MineHub 系统超管账户已完成初始化");
    }
}
