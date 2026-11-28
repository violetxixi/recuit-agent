package com.recruit.mailbox.dto;

import java.time.LocalDateTime;

/**
 * 当前用户邮箱绑定信息（返回前 IMAP 密码统一脱敏为 ****）。
 */
public class MailboxInfoResponse {

    private String email;
    /** 1=已验证 */
    private Integer verified;
    /** 1=默认邮箱（Agent 邮件工具使用） */
    private Integer isDefault;
    private String imapHost;
    private Integer imapPort;
    private Integer imapSsl;
    private String imapUsername;
    /** 已配置密码时返回 ****，未配置返回 null */
    private String imapPassword;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public Integer getVerified() { return verified; }
    public void setVerified(Integer verified) { this.verified = verified; }

    public Integer getIsDefault() { return isDefault; }
    public void setIsDefault(Integer isDefault) { this.isDefault = isDefault; }

    public String getImapHost() { return imapHost; }
    public void setImapHost(String imapHost) { this.imapHost = imapHost; }

    public Integer getImapPort() { return imapPort; }
    public void setImapPort(Integer imapPort) { this.imapPort = imapPort; }

    public Integer getImapSsl() { return imapSsl; }
    public void setImapSsl(Integer imapSsl) { this.imapSsl = imapSsl; }

    public String getImapUsername() { return imapUsername; }
    public void setImapUsername(String imapUsername) { this.imapUsername = imapUsername; }

    public String getImapPassword() { return imapPassword; }
    public void setImapPassword(String imapPassword) { this.imapPassword = imapPassword; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
