-- ============================================================================
-- V4: 移除后端预置模型体系 + 新增用户级激活模型表
-- 1) 删除启动时播种的内置模型记录（保留用户/管理员自己录入的模型，例如 qwen2.5:7b）
-- 2) 历史 BUILTIN scope 统一迁移为 PLATFORM（系统共享模型：ROOT 管理，全员可用）
-- 3) 新建 user_active_model 表：每个用户独立记录自己当前激活的模型
-- 4) 删除 model_type 列：模型不再区分"内置/自定义"
-- 全部使用 INFORMATION_SCHEMA 条件判断，保证幂等
-- ============================================================================

-- ---------- 1) 删除内置预设模型 ----------
SET @sql = IF(
  EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA='recruit' AND TABLE_NAME='llm_model_config' AND COLUMN_NAME='model_type'),
  'DELETE FROM llm_model_config WHERE model_type = ''BUILTIN''',
  'SELECT ''model_type not exists, skip delete'''
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 2) 旧 BUILTIN scope 迁移为共享 ----------
UPDATE llm_model_config SET model_scope = 'PLATFORM' WHERE model_scope = 'BUILTIN';

-- 系统默认（全员兜底）只允许是共享模型：历史私有模型上的 is_active 标记清零
UPDATE llm_model_config SET is_active = 0 WHERE model_scope <> 'PLATFORM' AND is_active = 1;

-- ---------- 3) 用户级激活模型表 ----------
CREATE TABLE IF NOT EXISTS user_active_model (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL COMMENT '用户 id',
  model_config_id BIGINT NOT NULL COMMENT '当前激活的模型配置 id（llm_model_config.id）',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_active (user_id),
  INDEX idx_active_model (model_config_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户级激活模型';

-- ---------- 4) 删除 model_type 列 ----------
SET @sql = IF(
  EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA='recruit' AND TABLE_NAME='llm_model_config' AND COLUMN_NAME='model_type'),
  'ALTER TABLE llm_model_config DROP COLUMN model_type',
  'SELECT ''model_type already dropped'''
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
