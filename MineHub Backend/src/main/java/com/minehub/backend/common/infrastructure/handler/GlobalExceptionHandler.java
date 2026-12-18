package com.minehub.backend.common.infrastructure.handler;

import cn.dev33.satoken.exception.NotLoginException;
import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.common.interfaces.results.Result;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Objects;

/**
 * 全局异常处理器
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 处理业务异常
     *
     * @param exception     业务异常
     * @return              业务异常响应
     */
    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusinessException(BusinessException exception) {
        log.warn("业务处理失败, 响应编码: {}, 异常消息: {}", exception.getCode(), exception.getMessage());
        return Result.error(exception.getCode(), exception.getMessage());
    }

    /**
     * 统一处理请求体和表单字段校验异常
     *
     * @param exception 参数校验异常
     */
    @ExceptionHandler(BindException.class)
    public Result<Void> handleBindException(BindException exception) {
        String message = exception.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(ResultCode.BAD_REQUEST.getMessage());
        return Result.error(ResultCode.BAD_REQUEST, message);
    }

    /**
     * 处理约束校验异常
     *
     * @param exception     约束校验异常
     * @return              参数校验失败响应
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public Result<Void> handleConstraintViolationException(ConstraintViolationException exception) {
        return Result.error(ResultCode.BAD_REQUEST, exception.getMessage());
    }

    /** 处理请求体解析失败, 参数缺失和参数类型错误 */
    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public Result<Void> handleBadRequest() { return Result.error(ResultCode.BAD_REQUEST); }

    /** 处理请求方法不支持异常 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public Result<Void> handleHttpRequestMethodNotSupportedException() {
        return Result.error(ResultCode.METHOD_NOT_ALLOWED);
    }

    /** 处理未登录异常 */
    @ExceptionHandler(NotLoginException.class)
    public Result<Void> handleNotLoginException() {
        return Result.error(ResultCode.UNAUTHORIZED);
    }

    /**
     * 处理未预期的系统异常
     *
     * @param exception     系统异常
     * @return              系统异常响应
     */
    @ExceptionHandler(Exception.class)
    public Result<Void> handleException(Exception exception) {
        log.error("系统处理异常", exception);
        return Result.error(ResultCode.INTERNAL_SERVER_ERROR);
    }
}
