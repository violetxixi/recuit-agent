-- =====================================================================
-- P1 增强版：统一审批中心、邀约只读确认、邮件标签
-- 说明：只做增量变更，不破坏 P0 表结构。
-- =====================================================================

-- ------------------------- 统一审批中心 -------------------------
CREATE TABLE t_recruit_approval (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  approval_no VARCHAR(64) NOT NULL,
  biz_type VARCHAR(24) NOT NULL COMMENT 'INVITATION / TOOL',
  biz_id BIGINT NOT NULL,
  title VARCHAR(255) NOT NULL,
  risk_level VARCHAR(4) NOT NULL DEFAULT 'L2',
  approval_mode VARCHAR(16) NOT NULL DEFAULT 'SINGLE' COMMENT 'SINGLE / DUAL',
  required_count INT NOT NULL DEFAULT 1,
  approved_count INT NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED/EXPIRED/CANCELED',
  applicant_id BIGINT NOT NULL,
  approver_ids VARCHAR(255) NULL COMMENT '已审批人，逗号分隔',
  last_comment VARCHAR(512) NULL,
  expire_time DATETIME(3) NULL,
  finish_time DATETIME(3) NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_approval_no (approval_no),
  UNIQUE KEY uk_biz (biz_type, biz_id),
  KEY idx_status (status, create_time),
  KEY idx_applicant (applicant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='统一审批中心';

-- ------------------------- 邀约：候选人只读确认 -------------------------
ALTER TABLE t_recruit_invitation
  ADD COLUMN confirm_token VARCHAR(64) NULL COMMENT '候选人确认页令牌' AFTER unsubscribe_token,
  ADD COLUMN response_status VARCHAR(32) NULL COMMENT 'ACCEPTED/DECLINED/RESCHEDULE_REQUESTED' AFTER confirm_token,
  ADD COLUMN response_time DATETIME(3) NULL COMMENT '候选人反馈时间' AFTER response_status,
  ADD COLUMN response_note VARCHAR(512) NULL COMMENT '候选人反馈备注/期望时间' AFTER response_time,
  ADD UNIQUE KEY uk_confirm_token (confirm_token);

-- ------------------------- 邮件：标签 -------------------------
ALTER TABLE t_recruit_mail_message
  ADD COLUMN tags_json VARCHAR(512) NULL COMMENT '人工标签 JSON 数组' AFTER classify_reason;
