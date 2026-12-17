package com.minehub.backend.common.infrastructure.exception;

import com.minehub.backend.common.interfaces.enums.ResultCode;
import lombok.Getter;

import java.io.Serial;

/**
 * 通用业务异常
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
public class BusinessException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;
    private final int code;

    /**
     * 根据响应码创建业务异常
     *
     * @param resultCode    响应码
     */
    public BusinessException(ResultCode resultCode) {
        super(resultCode.getMessage());
        this.code = resultCode.getCode();
    }

    /**
     * 根据响应码和异常消息创建业务异常
     *
     * @param resultCode    响应码
     * @param message       异常消息
     */
    public BusinessException(ResultCode resultCode, String message) {
        super(message);
        this.code = resultCode.getCode();
    }
}
