package com.recruit.mailsync.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户本地邮件副本（独立邮箱同步模块）。
 * <p>
 * 与 Agent 的实时 IMAP 读取完全隔离：本表只服务于"邮件同步"页面，
 * com.recruit.agent 包不得引用本模块的任何类（有架构单测守护）。
 * 正文以 AES/GCM 密文存于 {@code bodyCipher}，主题与摘要为明文（检索需要）。
 */
@TableName("mail_message")
public class MailMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 邮件所属用户：所有查询都必须带此条件，防止跨用户越权 */
    private Long userId;
    /** 所属绑定邮箱 user_mailbox.id */
    private Long mailboxId;
    /** 文件夹名，当前只同步 INBOX */
    private String folder;
    /** IMAP UID，(mailboxId, folder, uid) 唯一，保证重复同步幂等 */
    private Long uid;

    private String subject;
    private String fromName;
    private String fromAddr;
    private String toAddr;
    /** 邮件发送时间（取不到时为入库时间） */
    private LocalDateTime sentAt;
    /** 本地入库时间，列表按它倒序 */
    private LocalDateTime receivedAt;
    /** 正文摘要（明文，供关键词搜索） */
    private String snippet;
    /** 正文 AES/GCM 密文，出库时才解密 */
    private String bodyCipher;

    private Integer hasAttachment;
    /** 附件文件名（逗号分隔），供简历分类判定附件类型/名称维度 */
    private String attachmentNames;
    private Integer sizeBytes;
    /** 本地已读标记，不回写服务端 */
    private Integer isRead;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getMailboxId() { return mailboxId; }
    public void setMailboxId(Long mailboxId) { this.mailboxId = mailboxId; }

    public String getFolder() { return folder; }
    public void setFolder(String folder) { this.folder = folder; }

    public Long getUid() { return uid; }
    public void setUid(Long uid) { this.uid = uid; }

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

    public String getSnippet() { return snippet; }
    public void setSnippet(String snippet) { this.snippet = snippet; }

    public String getBodyCipher() { return bodyCipher; }
    public void setBodyCipher(String bodyCipher) { this.bodyCipher = bodyCipher; }

    public Integer getHasAttachment() { return hasAttachment; }
    public void setHasAttachment(Integer hasAttachment) { this.hasAttachment = hasAttachment; }

    public String getAttachmentNames() { return attachmentNames; }
    public void setAttachmentNames(String attachmentNames) { this.attachmentNames = attachmentNames; }

    public Integer getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Integer sizeBytes) { this.sizeBytes = sizeBytes; }

    public Integer getIsRead() { return isRead; }
    public void setIsRead(Integer isRead) { this.isRead = isRead; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
