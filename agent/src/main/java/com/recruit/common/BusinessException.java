package com.recruit.common;

/**
 * 业务异常。
 * <p>
 * 用于在业务流程中抛出可预期的失败（如参数校验不通过、状态不合法），
 * 由 {@link GlobalExceptionHandler} 统一转换为 {@link Result} 返回。
 */
public class BusinessException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Integer code;

    public BusinessException(String message) {
        super(message);
        this.code = Result.CODE_FAIL;
    }

    public BusinessException(Integer code, String message) {
        super(message);
        this.code = code;
    }

    public Integer getCode() {
        return code;
    }
}
