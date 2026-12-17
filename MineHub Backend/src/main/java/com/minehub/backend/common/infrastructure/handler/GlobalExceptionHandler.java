package com.minehub.backend.common.infrastructure.handler;

import com.minehub.backend.common.infrastructure.exception.BusinessException;
import com.minehub.backend.common.interfaces.enums.ResultCode;
import com.minehub.backend.common.interfaces.results.Result;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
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
        return new Result<>(exception.getCode(), exception.getMessage(), null);
    }

    /**
     * 处理请求参数校验异常
     *
     * @param exception     参数校验异常
     * @return              参数校验失败响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Void> handleMethodArgumentNotValidException(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(ResultCode.BAD_REQUEST.getMessage());
        return new Result<>(ResultCode.BAD_REQUEST.getCode(), message, null);
    }

    /**
     * 处理表单参数校验异常
     *
     * @param exception     表单参数校验异常
     * @return              参数校验失败响应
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
        return new Result<>(ResultCode.BAD_REQUEST.getCode(), message, null);
    }

    /**
     * 处理约束校验异常
     *
     * @param exception     约束校验异常
     * @return              参数校验失败响应
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public Result<Void> handleConstraintViolationException(ConstraintViolationException exception) {
        return new Result<>(ResultCode.BAD_REQUEST.getCode(), exception.getMessage(), null);
    }

    /**
     * 处理请求体解析异常
     *
     * @param exception     请求体解析异常
     * @return              请求参数错误响应
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public Result<Void> handleHttpMessageNotReadableException(HttpMessageNotReadableException exception) {
        return Result.error(ResultCode.BAD_REQUEST);
    }

    /**
     * 处理缺少请求参数异常
     *
     * @param exception     缺少请求参数异常
     * @return              请求参数错误响应
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public Result<Void> handleMissingServletRequestParameterException(MissingServletRequestParameterException exception) {
        return Result.error(ResultCode.BAD_REQUEST);
    }

    /**
     * 处理请求参数类型转换异常
     *
     * @param exception     请求参数类型转换异常
     * @return              请求参数错误响应
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public Result<Void> handleMethodArgumentTypeMismatchException(MethodArgumentTypeMismatchException exception) {
        return Result.error(ResultCode.BAD_REQUEST);
    }

    /**
     * 处理请求方法不支持异常
     *
     * @param exception     请求方法不支持异常
     * @return              请求方法不支持响应
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public Result<Void> handleHttpRequestMethodNotSupportedException(HttpRequestMethodNotSupportedException exception) {
        return Result.error(ResultCode.METHOD_NOT_ALLOWED);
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
