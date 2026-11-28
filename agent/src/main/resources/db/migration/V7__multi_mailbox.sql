-- ============================================================================
-- V7: 用户邮箱支持一对多绑定（最多 5 个），并新增默认邮箱概念
-- 1) 去掉 user_id 唯一约束（原一人一邮箱），改为普通索引
-- 2) 新增 is_default：Agent 邮件工具只读取默认邮箱
-- 3) 回填：存量数据（旧约束下每人最多一条）全部标记为默认，保证已有绑定关系不受影响
-- 4) email 的全局唯一索引 uk_mailbox_email 保持不变：同一邮箱同一时间只能绑定一个账号
-- ============================================================================

ALTER TABLE user_mailbox DROP INDEX uk_mailbox_user;

ALTER TABLE user_mailbox
  ADD COLUMN is_default TINYINT NOT NULL DEFAULT 0 COMMENT '1=默认邮箱，Agent 邮件工具使用' AFTER verified;

UPDATE user_mailbox SET is_default = 1;

ALTER TABLE user_mailbox ADD INDEX idx_mailbox_user (user_id);
