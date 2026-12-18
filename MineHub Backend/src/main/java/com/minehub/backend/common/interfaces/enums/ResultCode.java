package com.minehub.backend.common.interfaces.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 定义接口常用响应码
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Getter
@RequiredArgsConstructor
public enum ResultCode {

    SUCCESS(200, "操作成功"),
    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "未登录或认证失败"),
    FORBIDDEN(403, "没有操作权限"),
    NOT_FOUND(404, "请求资源不存在"),
    METHOD_NOT_ALLOWED(405, "请求方法不支持"),
    CONFLICT(409, "请求资源冲突"),
    UNPROCESSABLE_ENTITY(422, "请求参数校验失败"),
    TOO_MANY_REQUESTS(429, "请求过于频繁"),
    INTERNAL_SERVER_ERROR(500, "服务器内部错误"),
    SERVICE_UNAVAILABLE(503, "服务暂不可用");

    private final int code;
    private final String message;

    /**
     * 按响应编码查找, 未定义的编码返回 null
     *
     * @param code 响应编码
     */
    public static ResultCode fromCode(int code) {
        for (ResultCode item : values()) {
            if (item.code == code) return item;
        }
        return null;
    }
}
