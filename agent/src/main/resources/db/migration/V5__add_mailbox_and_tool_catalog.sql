-- ============================================================================
-- V5: 邮箱绑定 + Agent 工具分类体系
-- 1) user_mailbox：用户与邮箱的绑定关系（含 IMAP 连接配置，密码 AES 加密存储）
-- 2) tool_category：Agent 工具分类（支持父子层级，code 为统一命名编码）
-- 3) agent_tool：Agent 工具元数据（tool_code 对应 @Tool 方法名，用于按分类检索）
-- 4) 播种邮箱工具分类与 5 个邮件工具元数据（幂等：按唯一键 upsert）
-- 表结构变更统一走 Flyway，禁止在 Java 初始化类中手写 DDL。
-- ============================================================================

-- ---------- 1) 用户邮箱绑定表 ----------
CREATE TABLE IF NOT EXISTS user_mailbox (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL COMMENT '用户 id',
  email VARCHAR(128) NOT NULL COMMENT '已绑定邮箱（统一小写存储）',
  verified TINYINT NOT NULL DEFAULT 0 COMMENT '1=已完成归属验证',
  imap_host VARCHAR(128) NULL COMMENT 'IMAP 服务器地址',
  imap_port INT NULL COMMENT 'IMAP 端口，SSL 默认 993，非 SSL 默认 143',
  imap_ssl TINYINT NOT NULL DEFAULT 1 COMMENT '1=SSL(imaps)，0=明文 imap',
  imap_username VARCHAR(128) NULL COMMENT 'IMAP 登录账号，默认同邮箱',
  imap_password_cipher VARCHAR(512) NULL COMMENT 'IMAP 密码/授权码（AES/GCM 加密后存储）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_mailbox_user (user_id),
  UNIQUE KEY uk_mailbox_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户邮箱绑定与 IMAP 配置';

-- ---------- 2) Agent 工具分类表 ----------
-- code 统一命名规范：大写字母 + 数字 + 下划线，如 MAIL / MAIL_QUERY
CREATE TABLE IF NOT EXISTS tool_category (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  parent_id BIGINT NULL COMMENT '父分类 id，NULL 表示顶级分类',
  code VARCHAR(64) NOT NULL COMMENT '分类编码（全局唯一）',
  name VARCHAR(64) NOT NULL COMMENT '分类名称',
  sort INT NOT NULL DEFAULT 0 COMMENT '展示排序，数值越小越靠前',
  description VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_tool_category_code (code),
  INDEX idx_tool_category_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Agent 工具分类';

-- ---------- 3) Agent 工具元数据表 ----------
CREATE TABLE IF NOT EXISTS agent_tool (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  tool_code VARCHAR(64) NOT NULL COMMENT '工具编码，对应 @Tool 方法名，如 listMails',
  tool_name VARCHAR(64) NOT NULL COMMENT '工具展示名称',
  category_id BIGINT NULL COMMENT '所属分类 id（tool_category.id）',
  description VARCHAR(512) COMMENT '工具用途说明',
  enabled TINYINT NOT NULL DEFAULT 1 COMMENT '1=启用，0=停用',
  sort INT NOT NULL DEFAULT 0 COMMENT '同分类内展示排序',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_agent_tool_code (tool_code),
  INDEX idx_agent_tool_category (category_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Agent 工具元数据';

-- ---------- 4) 播种邮箱工具分类 ----------
-- 层级结构：邮箱工具(MAIL) → 邮件查询(MAIL_QUERY) / 邮件操作(MAIL_ACTION)
INSERT INTO tool_category (id, parent_id, code, name, sort, description) VALUES
  (1, NULL, 'MAIL',        '邮箱工具', 10, '与邮箱相关的邮件读取、筛选与状态维护工具'),
  (2, 1,    'MAIL_QUERY',  '邮件查询',  1, '邮件列表、按关键词/时间/发件人筛选、查看完整内容'),
  (3, 1,    'MAIL_ACTION', '邮件操作',  2, '邮件已读/未读等状态维护')
ON DUPLICATE KEY UPDATE
  parent_id = VALUES(parent_id),
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

-- ---------- 5) 播种邮箱工具元数据（tool_code 与 @Tool name 严格一致） ----------
INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort) VALUES
  ('listMails',     '查询邮件列表', 2, '查询当前登录用户收件箱的邮件列表，按时间倒序，支持分页', 1, 1),
  ('searchMails',   '筛选邮件',     2, '按关键词（主题/正文）、发件人、起止日期筛选邮件',       1, 2),
  ('getMailDetail', '查看邮件详情', 2, '查看指定邮件的完整正文与附件名列表',                     1, 3),
  ('markMailRead',  '标记邮件已读', 3, '将指定邮件标记为已读',                                   1, 1),
  ('markMailUnread','标记邮件未读', 3, '将指定邮件标记为未读',                                   1, 2)
ON DUPLICATE KEY UPDATE
  tool_name = VALUES(tool_name),
  category_id = VALUES(category_id),
  description = VALUES(description),
  enabled = VALUES(enabled),
  sort = VALUES(sort);
