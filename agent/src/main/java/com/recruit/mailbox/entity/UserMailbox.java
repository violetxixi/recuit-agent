package com.recruit.mailbox.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户邮箱绑定实体，对应表 user_mailbox。
 * <p>
 * 一个用户最多绑定 5 个邮箱（user_id 普通索引），一个邮箱只能被一个账号绑定（uk_mailbox_email 唯一索引）。
 * 每个用户最多一个默认邮箱（is_default=1），Agent 邮件工具只读取默认邮箱。
 * <p>
 * IMAP 配置用于后续 Agent 工具读取真实邮件：
 * imapPasswordCipher 存的是 AES/GCM 加密后的密文（复用 {@code AesEncryptor}），
 * 任何对外返回的接口都必须脱敏为 ****，禁止输出明文或密文。
 */
@TableName("user_mailbox")
public class UserMailbox {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户 id */
    private Long userId;

    /** 已绑定邮箱，统一小写存储 */
    private String email;

    /** 1=已完成归属验证，0=未验证（当前流程验证通过后才落库，理论上恒为 1） */
    private Integer verified;

    /** 1=默认邮箱：Agent 邮件工具与 IMAP 配置只针对默认邮箱；每个用户最多一个默认邮箱 */
    private Integer isDefault;

    /** IMAP 服务器地址，如 imap.qq.com */
    private String imapHost;

    /** IMAP 端口，SSL 默认 993，非 SSL 默认 143 */
    private Integer imapPort;

    /** 1=SSL(imaps)，0=明文 imap */
    private Integer imapSsl;

    /** IMAP 登录账号，默认同邮箱 */
    private String imapUsername;

    /** IMAP 密码/授权码（AES/GCM 加密后存储） */
    private String imapPasswordCipher;

    // ==================== 独立邮件同步状态（com.recruit.mailsync 使用） ====================

    /** IMAP UIDVALIDITY：服务端重新编号 UID 时会变化，变化即需全量重扫 */
    private Long uidValidity;

    /** 已同步到的最大 UID（增量同步起点，0 表示尚未同步过） */
    private Long lastUid;

    /** 同步状态：IDLE / SYNCING / SUCCESS / FAILED */
    private String syncStatus;

    /** 最近一次同步失败原因（成功时清空） */
    private String syncError;

    /** 最近一次同步完成时间 */
    private LocalDateTime lastSyncAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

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

    public String getImapPasswordCipher() { return imapPasswordCipher; }
    public void setImapPasswordCipher(String imapPasswordCipher) { this.imapPasswordCipher = imapPasswordCipher; }

    public Long getUidValidity() { return uidValidity; }
    public void setUidValidity(Long uidValidity) { this.uidValidity = uidValidity; }

    public Long getLastUid() { return lastUid; }
    public void setLastUid(Long lastUid) { this.lastUid = lastUid; }

    public String getSyncStatus() { return syncStatus; }
    public void setSyncStatus(String syncStatus) { this.syncStatus = syncStatus; }

    public String getSyncError() { return syncError; }
    public void setSyncError(String syncError) { this.syncError = syncError; }

    public LocalDateTime getLastSyncAt() { return lastSyncAt; }
    public void setLastSyncAt(LocalDateTime lastSyncAt) { this.lastSyncAt = lastSyncAt; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
