package com.recruit.mailbox.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * IMAP 连接配置请求（保存配置与连接测试共用）。
 * <p>
 * imapPassword 为空或为脱敏占位符 **** 时：
 * <ul>
 *   <li>保存配置：保留数据库中的原密码不变；</li>
 *   <li>连接测试：使用数据库中的原密码。</li>
 * </ul>
 */
public class ImapConfigRequest {

    @NotBlank(message = "IMAP 服务器地址不能为空")
    private String imapHost;

    @NotNull(message = "IMAP 端口不能为空")
    @Min(value = 1, message = "端口范围为 1-65535")
    @Max(value = 65535, message = "端口范围为 1-65535")
    private Integer imapPort;

    /** 是否 SSL：true=imaps，false=imap；为空按 true 处理 */
    private Boolean imapSsl;

    /** 登录账号，为空默认使用绑定邮箱 */
    private String imapUsername;

    /** 密码/授权码；为空或 **** 表示不修改 / 使用原密码 */
    private String imapPassword;

    public String getImapHost() { return imapHost; }
    public void setImapHost(String imapHost) { this.imapHost = imapHost; }

    public Integer getImapPort() { return imapPort; }
    public void setImapPort(Integer imapPort) { this.imapPort = imapPort; }

    public Boolean getImapSsl() { return imapSsl; }
    public void setImapSsl(Boolean imapSsl) { this.imapSsl = imapSsl; }

    public String getImapUsername() { return imapUsername; }
    public void setImapUsername(String imapUsername) { this.imapUsername = imapUsername; }

    public String getImapPassword() { return imapPassword; }
    public void setImapPassword(String imapPassword) { this.imapPassword = imapPassword; }
}
