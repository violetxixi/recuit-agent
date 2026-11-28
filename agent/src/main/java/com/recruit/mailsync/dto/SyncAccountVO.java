package com.recruit.mailsync.dto;

import java.time.LocalDateTime;

/**
 * 邮箱同步状态视图：每个绑定邮箱一条，前端左侧列表使用。
 */
public class SyncAccountVO {

    private Long mailboxId;
    private String email;
    /** 1=默认邮箱 */
    private Integer isDefault;
    /** 是否已配置 IMAP（未配置时不能同步） */
    private Boolean imapConfigured;
    /** IDLE / SYNCING / SUCCESS / FAILED */
    private String syncStatus;
    private LocalDateTime lastSyncAt;
    private Long lastUid;
    /** 本地已缓存邮件数 */
    private Long messageCount;
    private String syncError;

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

    public Long getLastUid() { return lastUid; }
    public void setLastUid(Long lastUid) { this.lastUid = lastUid; }

    public Long getMessageCount() { return messageCount; }
    public void setMessageCount(Long messageCount) { this.messageCount = messageCount; }

    public String getSyncError() { return syncError; }
    public void setSyncError(String syncError) { this.syncError = syncError; }
}
