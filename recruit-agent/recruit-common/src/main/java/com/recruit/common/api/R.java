package com.recruit.common.api;

import com.recruit.common.exception.ErrorCode;
import lombok.Data;

import java.io.Serializable;

/**
 * 统一响应体。
 */
@Data
public class R<T> implements Serializable {

    private int code;
    private String msg;
    private T data;
    private String traceId;

    public static <T> R<T> ok() {
        return ok(null);
    }

    public static <T> R<T> ok(T data) {
        R<T> r = new R<>();
        r.code = ErrorCode.SUCCESS.getCode();
        r.msg = ErrorCode.SUCCESS.getMessage();
        r.data = data;
        return r;
    }

    public static <T> R<T> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode.getMessage());
    }

    public static <T> R<T> fail(ErrorCode errorCode, String msg) {
        R<T> r = new R<>();
        r.code = errorCode.getCode();
        r.msg = msg;
        return r;
    }
}
