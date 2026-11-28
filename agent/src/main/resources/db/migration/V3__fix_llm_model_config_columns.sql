-- ============================================================================
-- V3: 补旧表缺失的列（baseline 时 V1 被跳过，旧 llm_model_config 没这些列）
-- 幂等：每个列/索引先查 INFORMATION_SCHEMA，不存在才 ADD
-- ============================================================================

-- ---------- 补 model_scope ----------
SET @sql = IF(
  NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA='recruit' AND TABLE_NAME='llm_model_config' AND COLUMN_NAME='model_scope'),
  'ALTER TABLE llm_model_config ADD COLUMN model_scope VARCHAR(16) NOT NULL DEFAULT ''PRIVATE'' COMMENT ''可见范围：BUILTIN/PLATFORM/PRIVATE'' AFTER model_type',
  'SELECT ''model_scope already exists'''
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 补 created_by ----------
SET @sql = IF(
  NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA='recruit' AND TABLE_NAME='llm_model_config' AND COLUMN_NAME='created_by'),
  'ALTER TABLE llm_model_config ADD COLUMN created_by BIGINT NULL COMMENT ''创建者userId，系统种子为NULL'' AFTER model_scope',
  'SELECT ''created_by already exists'''
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 补 category_id ----------
SET @sql = IF(
  NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA='recruit' AND TABLE_NAME='llm_model_config' AND COLUMN_NAME='category_id'),
  'ALTER TABLE llm_model_config ADD COLUMN category_id BIGINT NULL COMMENT ''模型分类'' AFTER created_by',
  'SELECT ''category_id already exists'''
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 补索引 idx_model_category ----------
SET @sql = IF(
  NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA='recruit' AND TABLE_NAME='llm_model_config' AND INDEX_NAME='idx_model_category'),
  'ALTER TABLE llm_model_config ADD INDEX idx_model_category (category_id)',
  'SELECT ''idx_model_category already exists'''
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 补索引 idx_model_scope ----------
SET @sql = IF(
  NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA='recruit' AND TABLE_NAME='llm_model_config' AND INDEX_NAME='idx_model_scope'),
  'ALTER TABLE llm_model_config ADD INDEX idx_model_scope (model_scope)',
  'SELECT ''idx_model_scope already exists'''
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
