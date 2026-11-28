-- ============================================================================
-- V9: 自动化邮件分类（简历识别）+ 人工审核 + 标注回流
-- 1) mail_message 增加附件文件名列：分类需要「附件类型/名称」这一维度
-- 2) mail_classification：每封邮件一条分类结果，既是结果表也是全链路判定日志
-- 3) mail_classification_label：分类标注数据回流，供后续模型迭代
-- ============================================================================

ALTER TABLE mail_message
  ADD COLUMN attachment_names VARCHAR(1024) NULL COMMENT '附件文件名（逗号分隔），供简历分类判定' AFTER has_attachment;

CREATE TABLE IF NOT EXISTS mail_classification (
  id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  mail_id          BIGINT       NOT NULL COMMENT 'mail_message.id',
  mailbox_id       BIGINT       NOT NULL COMMENT '所属绑定邮箱 user_mailbox.id',
  user_id          BIGINT       NOT NULL COMMENT '邮件归属用户（隔离维度）',
  subject          VARCHAR(512) NULL COMMENT '主题快照（便于脱离邮件表展示）',
  from_name        VARCHAR(128) NULL COMMENT '发件人显示名快照',
  from_addr        VARCHAR(255) NULL COMMENT '发件人地址快照',
  attachment_names VARCHAR(1024) NULL COMMENT '附件文件名快照',
  ai_is_resume     TINYINT      NULL COMMENT 'AI 初步判定：1=简历 0=非简历 NULL=无法判定',
  is_resume        TINYINT      NULL COMMENT '最终分类结果：1=简历 0=非简历 NULL=待人工审核',
  confidence       DECIMAL(5,4) NOT NULL DEFAULT 0 COMMENT '判定置信度 0~1',
  judge_source     VARCHAR(16)  NOT NULL DEFAULT 'RULE' COMMENT '判定来源：RULE / LLM / NONE',
  reason           VARCHAR(1000) NULL COMMENT '判定依据说明',
  matched_rules    VARCHAR(2000) NULL COMMENT '命中的规则列表（JSON 数组）',
  status           VARCHAR(24)  NOT NULL DEFAULT 'PENDING_REVIEW' COMMENT '自动通过/待人工审核/已人工审核',
  model_id         VARCHAR(128) NULL COMMENT 'LLM 判定使用的模型标识',
  cost_ms          INT          NOT NULL DEFAULT 0 COMMENT '本次分类耗时（毫秒）',
  synced_to_resume TINYINT      NOT NULL DEFAULT 0 COMMENT '1=结果已同步到简历系统（本地标记）',
  review_by        BIGINT       NULL COMMENT '人工审核人 user_id',
  review_time      DATETIME     NULL COMMENT '人工审核时间',
  create_time      DATETIME     NOT NULL,
  update_time      DATETIME     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_classify_mail (mail_id),
  KEY idx_classify_user_status (user_id, status),
  KEY idx_classify_user_time (user_id, create_time),
  KEY idx_classify_mailbox (mailbox_id),
  CONSTRAINT chk_classify_status CHECK (
    status IN ('AUTO_APPROVED', 'PENDING_REVIEW', 'MANUAL_APPROVED', 'MANUAL_REJECTED')
  )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '邮件分类结果与全链路判定日志';

CREATE TABLE IF NOT EXISTS mail_classification_label (
  id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  mail_id           BIGINT       NOT NULL COMMENT 'mail_message.id',
  classification_id BIGINT       NOT NULL COMMENT 'mail_classification.id',
  mailbox_id        BIGINT       NOT NULL COMMENT '所属邮箱（全量重扫时按邮箱清理）',
  user_id           BIGINT       NOT NULL COMMENT '归属用户',
  label             TINYINT      NOT NULL COMMENT '标注结果：1=简历 0=非简历',
  label_source      VARCHAR(16)  NOT NULL COMMENT 'AUTO=模型自动标注 / MANUAL=人工审核标注',
  confidence        DECIMAL(5,4) NULL COMMENT '标注时的置信度',
  operator_id       BIGINT       NULL COMMENT '人工标注人 user_id',
  create_time       DATETIME     NOT NULL,
  PRIMARY KEY (id),
  KEY idx_label_user_time (user_id, create_time),
  KEY idx_label_mail (mail_id),
  KEY idx_label_mailbox (mailbox_id),
  CONSTRAINT chk_label_source CHECK (label_source IN ('AUTO', 'MANUAL'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '分类标注回流数据（模型迭代用）';
