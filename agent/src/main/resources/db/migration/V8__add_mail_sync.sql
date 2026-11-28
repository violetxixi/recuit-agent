-- ============================================================================
-- V8: 独立邮箱同步模块（用户专属本地邮件镜像，与 Agent 实时 IMAP 工具隔离）
-- 1) user_mailbox 增加增量同步状态（UIDVALIDITY + last_uid）
-- 2) mail_message 存储邮件本地副本，正文 AES/GCM 加密（body_cipher）
-- 3) (mailbox_id, folder, uid) 唯一：重复同步同一封邮件天然幂等
-- ============================================================================

ALTER TABLE user_mailbox
  ADD COLUMN uid_validity BIGINT NULL COMMENT 'IMAP UIDVALIDITY，变化表示服务端 UID 重新编号需全量重扫' AFTER imap_password_cipher,
  ADD COLUMN last_uid BIGINT NOT NULL DEFAULT 0 COMMENT '已同步到的最大 UID（增量同步起点）' AFTER uid_validity,
  ADD COLUMN sync_status VARCHAR(16) NULL COMMENT 'IDLE/SYNCING/SUCCESS/FAILED' AFTER last_uid,
  ADD COLUMN sync_error VARCHAR(512) NULL COMMENT '最近一次同步失败原因' AFTER sync_status,
  ADD COLUMN last_sync_at DATETIME NULL COMMENT '最近一次同步完成时间' AFTER sync_error;

CREATE TABLE IF NOT EXISTS mail_message (
  id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id         BIGINT       NOT NULL COMMENT '邮件所属用户（隔离维度）',
  mailbox_id      BIGINT       NOT NULL COMMENT '所属绑定邮箱 user_mailbox.id',
  folder          VARCHAR(64)  NOT NULL DEFAULT 'INBOX' COMMENT '文件夹名，当前只同步 INBOX',
  uid             BIGINT       NOT NULL COMMENT 'IMAP UID',
  subject         VARCHAR(512) NULL COMMENT '主题（明文，供搜索）',
  from_name       VARCHAR(128) NULL COMMENT '发件人显示名',
  from_addr       VARCHAR(255) NULL COMMENT '发件人地址',
  to_addr         VARCHAR(1024) NULL COMMENT '收件人地址串',
  sent_at         DATETIME     NULL COMMENT '邮件发送时间',
  received_at     DATETIME     NULL COMMENT '本地入库时间（列表排序用）',
  snippet         VARCHAR(500) NULL COMMENT '正文摘要（明文，供搜索）',
  body_cipher     LONGTEXT     NULL COMMENT '正文 AES/GCM 密文，出库解密',
  has_attachment  TINYINT      NOT NULL DEFAULT 0 COMMENT '1=含附件',
  size_bytes      INT          NOT NULL DEFAULT 0 COMMENT '邮件大小（字节）',
  is_read         TINYINT      NOT NULL DEFAULT 0 COMMENT '本地已读标记，不影响服务端',
  create_time     DATETIME     NOT NULL,
  update_time     DATETIME     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_mail_uid (mailbox_id, folder, uid),
  KEY idx_mail_owner (user_id, mailbox_id, received_at),
  KEY idx_mail_mailbox (mailbox_id, received_at),
  FULLTEXT KEY ft_mail_search (subject, snippet) WITH PARSER ngram
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户本地邮件副本（独立同步模块）';
