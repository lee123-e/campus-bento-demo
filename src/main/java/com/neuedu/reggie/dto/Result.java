package com.neuedu.reggie.dto;

/** 约定接口响应体的业务码、提示和数据。HTTP 状态由接口另外设置。 */
public record Result<T>(int code, String message, T data) {

    public static final int INVALID_REQUEST = 400;
    public static final int INVALID_VERIFICATION_CODE = 4001;

    public static <T> Result<T> success(T data) {
        return new Result<>(200, "操作成功。", data);
    }

    public static <T> Result<T> failure(int code, String message) {
        return new Result<>(code, message, null);
    }
}
