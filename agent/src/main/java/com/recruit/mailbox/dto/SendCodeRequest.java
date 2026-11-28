package com.recruit.mailbox.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** 发送邮箱验证码请求 */
public class SendCodeRequest {

    @NotBlank(message = "邮箱不能为空")
    @Email(message = "邮箱格式不正确")
    private String email;

    /**
     * 验证码用途：BIND（绑定，默认）/ UNBIND（解绑）/ DEFAULT（设为默认）。
     * 用途参与 Redis key，绑定验证码不能用于解绑，避免越权操作。
     */
    private String purpose;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPurpose() { return purpose; }
    public void setPurpose(String purpose) { this.purpose = purpose; }
}
