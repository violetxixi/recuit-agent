-- ============================================================================
-- V6: 对话数据持久化（会话 + 消息）
-- 1) chat_session：会话主表（用户、标题、状态、消息计数、最近消息摘要、乐观锁版本）
-- 2) chat_message：会话内消息（归属会话与用户、角色、内容）
-- 约束与索引：
--   - 所有关键字段 NOT NULL + 默认值，status/role 使用 CHECK 约束限定取值
--   - 会话列表按 (user_id, update_time) 走索引；消息按 (session_id, id) 顺序读取
-- ============================================================================

CREATE TABLE IF NOT EXISTS chat_session (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL COMMENT '所属用户 id',
  title VARCHAR(128) NOT NULL DEFAULT '新会话' COMMENT '会话标题',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '会话状态：ACTIVE/ARCHIVED',
  message_count INT NOT NULL DEFAULT 0 COMMENT '消息条数（写入时原子递增）',
  last_message_preview VARCHAR(255) NULL COMMENT '最近一条消息摘要，用于列表展示',
  last_message_at DATETIME NULL COMMENT '最近一条消息时间',
  version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_chat_session_user_time (user_id, update_time),
  KEY idx_chat_session_user_status (user_id, status),
  CONSTRAINT chk_chat_session_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话会话';

CREATE TABLE IF NOT EXISTS chat_message (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  session_id BIGINT NOT NULL COMMENT '所属会话 id',
  user_id BIGINT NOT NULL COMMENT '所属用户 id（与会话一致，冗余用于权限校验）',
  role VARCHAR(16) NOT NULL COMMENT '消息角色：USER/ASSISTANT/SYSTEM/TOOL',
  content MEDIUMTEXT NOT NULL COMMENT '消息内容',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_chat_message_session (session_id, id),
  KEY idx_chat_message_user_time (user_id, create_time),
  CONSTRAINT chk_chat_message_role CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM', 'TOOL'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话消息';
