package com.recruit.mailsync.dto;

import java.time.LocalDateTime;

/**
 * 邮件列表项（不含正文，正文在详情接口才解密返回，避免列表接口传输大字段）。
 */
public class MailMessageVO {

    private Long id;
    private String subject;
    private String fromName;
    private String fromAddr;
    private LocalDateTime sentAt;
    /** 本地入库时间（列表倒序依据） */
    private LocalDateTime receivedAt;
    private String snippet;
    private Integer hasAttachment;
    private Integer isRead;
    private Integer sizeBytes;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }

    public String getFromAddr() { return fromAddr; }
    public void setFromAddr(String fromAddr) { this.fromAddr = fromAddr; }

    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }

    public String getSnippet() { return snippet; }
    public void setSnippet(String snippet) { this.snippet = snippet; }

    public Integer getHasAttachment() { return hasAttachment; }
    public void setHasAttachment(Integer hasAttachment) { this.hasAttachment = hasAttachment; }

    public Integer getIsRead() { return isRead; }
    public void setIsRead(Integer isRead) { this.isRead = isRead; }

    public Integer getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Integer sizeBytes) { this.sizeBytes = sizeBytes; }
}
