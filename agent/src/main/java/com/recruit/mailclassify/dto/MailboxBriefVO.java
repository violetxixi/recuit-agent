package com.recruit.mailclassify.dto;

import java.time.LocalDateTime;

/**
 * 邮箱概览：聊天 Agent 回答"我有哪些邮箱"时使用。
 * <p>
 * 只暴露必要的展示字段，不包含任何 IMAP 密码/账号等敏感信息；
 * {@code messageCount} 是该邮箱在本地同步模块中已同步的邮件数量。
 */
public class MailboxBriefVO {

    /** 绑定邮箱 id（user_mailbox.id），后续查询该邮箱邮件时使用 */
    private Long mailboxId;

    /** 邮箱地址（脱敏不需要，用户自己的邮箱） */
    private String email;

    /** 1=默认邮箱（Agent 实时 IMAP 工具只读默认邮箱） */
    private Integer isDefault;

    /** 是否已配置 IMAP（未配置时无法手动/定时同步，本地邮件数可能为 0） */
    private Boolean imapConfigured;

    /** 同步状态：IDLE / SYNCING / SUCCESS / FAILED */
    private String syncStatus;

    /** 最近一次同步完成时间 */
    private LocalDateTime lastSyncAt;

    /** 已同步到本地的邮件数量 */
    private Long messageCount;

    public Long getMailboxId() { return mailboxId; }
    public void setMailboxId(Long mailboxId) { this.mailboxId = mailboxId; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public Integer getIsDefault() { return isDefault; }
    public void setIsDefault(Integer isDefault) { this.isDefault = isDefault; }

    public Boolean getImapConfigured() { return imapConfigured; }
    public void setImapConfigured(Boolean imapConfigured) { this.imapConfigured = imapConfigured; }

    public String getSyncStatus() { return syncStatus; }
    public void setSyncStatus(String syncStatus) { this.syncStatus = syncStatus; }

    public LocalDateTime getLastSyncAt() { return lastSyncAt; }
    public void setLastSyncAt(LocalDateTime lastSyncAt) { this.lastSyncAt = lastSyncAt; }

    public Long getMessageCount() { return messageCount; }
    public void setMessageCount(Long messageCount) { this.messageCount = messageCount; }
}
