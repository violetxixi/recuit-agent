package com.recruit.mailbox.dto;

/**
 * 发送验证码结果。
 * <p>
 * 未配置 SMTP（spring.mail.host 为空）时为"开发模式"：
 * sent=false，验证码写入服务端日志并随 devCode 返回，方便本地自测。
 * 生产环境配置 SMTP 后 sent=true 且 devCode 为 null。
 */
public class SendCodeResponse {

    private final boolean sent;
    private final String message;
    /** 仅开发模式下返回验证码，生产环境为 null */
    private final String devCode;

    public SendCodeResponse(boolean sent, String message, String devCode) {
        this.sent = sent;
        this.message = message;
        this.devCode = devCode;
    }

    public boolean isSent() { return sent; }
    public String getMessage() { return message; }
    public String getDevCode() { return devCode; }
}
