package com.recruit.mailbox.dto;

/**
 * IMAP 连接测试结果。
 * <p>
 * 与 LLM 连接测试一致：网络/认证失败属于可预期的业务结果，
 * 返回 success=false + message，不抛异常（HTTP 仍为 200 + code=0）。
 */
public class ImapTestResult {

    private final boolean success;
    private final String message;

    public ImapTestResult(boolean success, String message) {
        this.success = success;
        this.message = message;
    }

    public boolean isSuccess() { return success; }
    public String getMessage() { return message; }
}
