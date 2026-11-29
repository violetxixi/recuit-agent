package com.recruit.mailclassify.dto;

import java.time.LocalDateTime;

/**
 * 同步邮件摘要：聊天 Agent 回答"某个邮箱有哪些邮件"时使用。
 * <p>
 * 数据来自本地同步副本（mail_message），因此天然带 {@code mailId}，
 * 可直接作为 {@code classifyMail} 工具的入参；分类信息为该邮件已有的分类结果（未分类时为空）。
 * 不包含正文密文/明文，正文只在分类详情或邮件详情工具中按需返回。
 */
public class SyncedMailBriefVO {

    /** 本地邮件 id（mail_message.id），分类工具使用这个 id */
    private Long mailId;

    private Long mailboxId;

    /** 所属邮箱地址 */
    private String mailboxEmail;

    private String subject;
    private String fromName;
    private String fromAddr;

    /** 接收时间（本地入库时间） */
    private LocalDateTime receivedAt;

    /** 附件名，逗号分隔 */
    private String attachmentNames;

    /** 本地已读标记：1 已读，0 未读 */
    private Integer isRead;

    /** 已有分类记录 id；未分类为 null */
    private Long classificationId;

    /** 已有分类状态；未分类为 null */
    private String classifyStatus;

    /** 分类结论：1 简历，0 非简历；未分类或待人工审核时为 null */
    private Integer isResume;

    public Long getMailId() { return mailId; }
    public void setMailId(Long mailId) { this.mailId = mailId; }

    public Long getMailboxId() { return mailboxId; }
    public void setMailboxId(Long mailboxId) { this.mailboxId = mailboxId; }

    public String getMailboxEmail() { return mailboxEmail; }
    public void setMailboxEmail(String mailboxEmail) { this.mailboxEmail = mailboxEmail; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }

    public String getFromAddr() { return fromAddr; }
    public void setFromAddr(String fromAddr) { this.fromAddr = fromAddr; }

    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }

    public String getAttachmentNames() { return attachmentNames; }
    public void setAttachmentNames(String attachmentNames) { this.attachmentNames = attachmentNames; }

    public Integer getIsRead() { return isRead; }
    public void setIsRead(Integer isRead) { this.isRead = isRead; }

    public Long getClassificationId() { return classificationId; }
    public void setClassificationId(Long classificationId) { this.classificationId = classificationId; }

    public String getClassifyStatus() { return classifyStatus; }
    public void setClassifyStatus(String classifyStatus) { this.classifyStatus = classifyStatus; }

    public Integer getIsResume() { return isResume; }
    public void setIsResume(Integer isResume) { this.isResume = isResume; }
}
