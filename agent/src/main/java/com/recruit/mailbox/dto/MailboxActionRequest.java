package com.recruit.mailbox.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * 对已绑定邮箱执行操作（解绑 / 设为默认）的请求。
 * <p>
 * 两个操作都会变更绑定关系，必须携带发往该邮箱的验证码完成所有权确认。
 */
public class MailboxActionRequest {

    @NotBlank(message = "邮箱不能为空")
    @Email(message = "邮箱格式不正确")
    private String email;

    @NotBlank(message = "验证码不能为空")
    private String code;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
}
