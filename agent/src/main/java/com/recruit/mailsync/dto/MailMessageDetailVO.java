package com.recruit.mailsync.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 邮件详情：在列表项基础上增加收件人与解密后的正文。
 */
public class MailMessageDetailVO {

    private Long id;
    private String mailboxEmail;
    private String subject;
    private String fromName;
    private String fromAddr;
    private String toAddr;
    private LocalDateTime sentAt;
    private LocalDateTime receivedAt;
    /** 解密后的正文（AES/GCM 出库解密） */
    private String body;
    /** 附件文件名列表（由 attachment_names 逗号分隔拆分） */
    private List<String> attachments;
    private Integer hasAttachment;
    private Integer isRead;
    private Integer sizeBytes;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getMailboxEmail() { return mailboxEmail; }
    public void setMailboxEmail(String mailboxEmail) { this.mailboxEmail = mailboxEmail; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }

    public String getFromAddr() { return fromAddr; }
    public void setFromAddr(String fromAddr) { this.fromAddr = fromAddr; }

    public String getToAddr() { return toAddr; }
    public void setToAddr(String toAddr) { this.toAddr = toAddr; }

    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public List<String> getAttachments() { return attachments; }
    public void setAttachments(List<String> attachments) { this.attachments = attachments; }

    public Integer getHasAttachment() { return hasAttachment; }
    public void setHasAttachment(Integer hasAttachment) { this.hasAttachment = hasAttachment; }

    public Integer getIsRead() { return isRead; }
    public void setIsRead(Integer isRead) { this.isRead = isRead; }

    public Integer getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Integer sizeBytes) { this.sizeBytes = sizeBytes; }
}
