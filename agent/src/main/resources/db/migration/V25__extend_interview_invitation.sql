-- ============================================================================
-- V25: 面试邀约增强（真实业务场景）
-- 1) interview_mode  面试方式：ONLINE（视频）/ ONSITE（现场）
-- 2) location        现场面试地点（ONLINE 时为空）
-- 3) note            招聘方给候选人的补充说明（面试须知、联系人等）
-- 4) expire_at       候选人确认截止时间（每个邀约独立，重发/重新邀约时顺延）
-- 全部 DDL 条件化执行，可重复运行（Flyway 补丁幂等）
-- ============================================================================

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_invitation' AND COLUMN_NAME = 'interview_mode');
SET @s := IF(@c = 0,
  'ALTER TABLE interview_invitation ADD COLUMN interview_mode VARCHAR(16) NOT NULL DEFAULT ''ONLINE'' COMMENT ''面试方式：ONLINE 视频 / ONSITE 现场'' AFTER interviewer_email',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_invitation' AND COLUMN_NAME = 'location');
SET @s := IF(@c = 0,
  'ALTER TABLE interview_invitation ADD COLUMN location VARCHAR(256) NULL COMMENT ''现场面试地点（ONLINE 为空）'' AFTER interview_mode',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_invitation' AND COLUMN_NAME = 'note');
SET @s := IF(@c = 0,
  'ALTER TABLE interview_invitation ADD COLUMN note VARCHAR(512) NULL COMMENT ''给候选人的补充说明'' AFTER location',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_invitation' AND COLUMN_NAME = 'expire_at');
SET @s := IF(@c = 0,
  'ALTER TABLE interview_invitation ADD COLUMN expire_at DATETIME NULL COMMENT ''候选人确认截止时间（为空时按 create_time + TTL 计算）'' AFTER note',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;
