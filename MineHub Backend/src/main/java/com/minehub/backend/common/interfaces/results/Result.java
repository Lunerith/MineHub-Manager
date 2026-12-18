package com.minehub.backend.common.interfaces.results;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.minehub.backend.common.interfaces.enums.ResultCode;

/**
 * 定义接口统一响应结构
 *
 * @param <T>     响应数据类型
 * @param code    响应编码
 * @param message 响应消息
 * @param data    响应数据
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"code", "message", "data"})
public record Result<T>(int code, String message, T data) {

    /**
     * 创建成功响应
     *
     * @param data  响应数据
     * @param <T>   响应数据类型
     * @return      成功响应
     */
    public static <T> Result<T> success(T data) {
        return new Result<>(
                ResultCode.SUCCESS.getCode(),
                ResultCode.SUCCESS.getMessage(),
                data
        );
    }

    /** 创建无响应数据的成功结果 */
    public static Result<Void> success() { return success(null); }

    /**
     * 使用默认消息创建失败响应
     *
     * @param resultCode 响应码
     * @param <T>        响应数据类型
     */
    public static <T> Result<T> error(ResultCode resultCode) {
        return error(resultCode, resultCode.getMessage());
    }

    /**
     * 使用自定义消息创建失败响应
     *
     * @param resultCode 响应码
     * @param message    响应消息
     * @param <T>        响应数据类型
     */
    public static <T> Result<T> error(ResultCode resultCode, String message) {
        return error(resultCode.getCode(), message);
    }

    /**
     * 保留业务异常中的响应编码和消息
     *
     * @param code    响应编码
     * @param message 响应消息
     * @param <T>     响应数据类型
     */
    public static <T> Result<T> error(int code, String message) {
        return new Result<>(code, message, null);
    }
}
