-- ============================================================================
-- V16: 邮件分类 → 简历管理 自动导入链路
-- 1) mail_classification 增加导入状态，记录是否已生成简历、失败/跳过原因
-- 2) resume 增加 source_mail_id，唯一约束保证同一封邮件只导入一次
-- 全部 DDL 条件化执行，可重复运行（Flyway 补丁幂等）
-- ============================================================================

-- ---------- 1) mail_classification 导入字段 ----------
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mail_classification' AND COLUMN_NAME = 'resume_id');
SET @s := IF(@c = 0,
  'ALTER TABLE mail_classification ADD COLUMN resume_id BIGINT NULL COMMENT ''导入生成的简历 id'' AFTER synced_to_resume',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mail_classification' AND COLUMN_NAME = 'import_status');
SET @s := IF(@c = 0,
  'ALTER TABLE mail_classification ADD COLUMN import_status VARCHAR(24) NOT NULL DEFAULT ''NOT_IMPORTED'' COMMENT ''NOT_IMPORTED/IMPORTED/SKIPPED/FAILED'' AFTER resume_id',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mail_classification' AND COLUMN_NAME = 'import_error');
SET @s := IF(@c = 0,
  'ALTER TABLE mail_classification ADD COLUMN import_error VARCHAR(1000) NULL COMMENT ''导入跳过/失败原因'' AFTER import_status',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mail_classification' AND COLUMN_NAME = 'import_time');
SET @s := IF(@c = 0,
  'ALTER TABLE mail_classification ADD COLUMN import_time DATETIME NULL COMMENT ''最近一次导入尝试时间'' AFTER import_error',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mail_classification' AND INDEX_NAME = 'idx_cls_import');
SET @s := IF(@c = 0,
  'ALTER TABLE mail_classification ADD KEY idx_cls_import (user_id, import_status)',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 2) resume 来源邮件字段 ----------
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume' AND COLUMN_NAME = 'source_mail_id');
SET @s := IF(@c = 0,
  'ALTER TABLE resume ADD COLUMN source_mail_id BIGINT NULL COMMENT ''来源邮件 mail_message.id（手动上传为空）'' AFTER user_id',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 同一用户同一封邮件只允许导入一份简历；NULL 可重复（手动上传）
SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume' AND INDEX_NAME = 'uk_resume_source_mail');
SET @s := IF(@c = 0,
  'ALTER TABLE resume ADD UNIQUE KEY uk_resume_source_mail (user_id, source_mail_id)',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;
