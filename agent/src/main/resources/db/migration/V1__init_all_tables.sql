-- ============================================================================
-- V1: 全量建表（首次启动执行一次）
-- 顺序：sys_user → sys_category → llm_model_config（llm_model_config 引用 category_id）
-- ============================================================================

-- 用户表
CREATE TABLE IF NOT EXISTS sys_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(64) NOT NULL,
  password VARCHAR(255) NOT NULL COMMENT 'BCrypt 加密后的密码',
  role VARCHAR(16) NOT NULL DEFAULT 'USER' COMMENT 'ROOT / USER',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户';

-- 模型分类表
CREATE TABLE IF NOT EXISTS sys_category (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(32) NOT NULL,
  sort INT NOT NULL DEFAULT 0,
  description VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_category_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='LLM 模型分类';

-- LLM 模型配置表
-- 注意：api_key 存 AES/GCM 加密后的密文（Base64(IV + 密文 + tag)），不是明文
CREATE TABLE IF NOT EXISTS llm_model_config (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  model_name VARCHAR(128) NOT NULL COMMENT '展示名称，如"通义千问-Max"',
  model_type VARCHAR(16) NOT NULL COMMENT 'BUILTIN=系统内置 / CUSTOM=用户上传',
  model_scope VARCHAR(16) NOT NULL DEFAULT 'PRIVATE' COMMENT 'BUILTIN=全平台可见 / PLATFORM=ROOT发布全平台 / PRIVATE=仅创建者可见',
  created_by BIGINT NULL COMMENT '创建者 userId（系统种子为 NULL）',
  category_id BIGINT NULL COMMENT '模型分类 id，引用 sys_category.id',
  api_base VARCHAR(256) NOT NULL COMMENT 'API Base URL',
  api_key VARCHAR(512) COMMENT 'AES/GCM 加密后的 API Key 密文，留空表示未配置',
  model_id VARCHAR(128) NOT NULL COMMENT '调用时传给模型服务的模型 ID，如 qwen-plus',
  is_active TINYINT NOT NULL DEFAULT 0 COMMENT '1=当前激活（全局唯一）',
  status VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED / DISABLED',
  remark VARCHAR(512),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_model_id (model_id),
  INDEX idx_model_category (category_id),
  INDEX idx_model_scope (model_scope)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='LLM 多模型配置';
