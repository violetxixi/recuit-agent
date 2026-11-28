package com.recruit.common;

import java.io.Serializable;

/**
 * 统一返回体。
 * <p>
 * 约定：
 * <ul>
 *     <li>{@code code = 0} 表示成功；非 0 表示业务失败。</li>
 *     <li>{@code message} 为可读提示；{@code data} 为业务载荷，可为 null。</li>
 *     <li>HTTP 状态码默认 200，错误信息由 body 中的 code/message 表达。</li>
 * </ul>
 *
 * @param <T> 业务数据类型
 */
public class Result<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 成功码 */
    public static final int CODE_SUCCESS = 0;
    /** 通用失败码 */
    public static final int CODE_FAIL = 500;

    private Integer code;
    private String message;
    private T data;

    public Result() {
    }

    public Result(Integer code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    /** 成功，携带数据 */
    public static <T> Result<T> success(T data) {
        return new Result<>(CODE_SUCCESS, "success", data);
    }

    /** 成功，无数据 */
    public static <T> Result<T> success() {
        return success(null);
    }

    /** 失败，自定义码与提示 */
    public static <T> Result<T> error(Integer code, String message) {
        return new Result<>(code, message, null);
    }

    /** 失败，通用码 */
    public static <T> Result<T> error(String message) {
        return error(CODE_FAIL, message);
    }

    public Integer getCode() {
        return code;
    }

    public void setCode(Integer code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}
