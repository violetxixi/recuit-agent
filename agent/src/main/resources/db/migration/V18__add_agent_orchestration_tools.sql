-- ============================================================================
-- V18: 多 Agent 编排工具注册 + 简历来源标记
-- 说明：resume.source_mail_id、mail_classification 导入状态字段已由 V16 补齐，
--       本脚本只做增量：
-- 1) resume 增加 source 列（UPLOAD / MAIL），用于区分手动上传与邮件附件入库；
-- 2) 新增 AGENT_DELEGATION 工具分类，并注册附件入库工具与 4 个 agent-as-tool 委派工具。
-- 所有 DDL 条件化执行，可重复运行（幂等）。
-- 依赖：V5（tool_category / agent_tool）、V10（resume）、V16（resume.source_mail_id）
-- ============================================================================

-- ---------- 1) resume.source ----------
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume' AND COLUMN_NAME = 'source');
SET @s := IF(@c = 0,
  'ALTER TABLE resume ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT ''UPLOAD'' COMMENT ''来源：UPLOAD=手动上传，MAIL=邮件附件'' AFTER source_mail_id',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 2) 工具分类与工具注册 ----------
INSERT INTO tool_category (parent_id, code, name, sort, description) VALUES
  (NULL, 'AGENT_DELEGATION', '多Agent编排', 50, '主 Agent 按业务域委派子 Agent 的编排工具')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort) VALUES
  ('importResumeFromMail', '导入邮件附件简历',
   (SELECT id FROM tool_category WHERE code = 'RESUME_PARSE' LIMIT 1),
   '把已判定为简历的邮件附件下载、落盘、解析并生成简历记录（幂等）', 1, 5),
  ('askMailAgent', '委派邮件助手',
   (SELECT id FROM tool_category WHERE code = 'AGENT_DELEGATION' LIMIT 1),
   '把实时收件箱读取/检索任务委派给邮件子 Agent', 1, 1),
  ('askClassifyAgent', '委派邮件分类助手',
   (SELECT id FROM tool_category WHERE code = 'AGENT_DELEGATION' LIMIT 1),
   '把已同步邮件与简历分类相关任务委派给分类子 Agent', 1, 2),
  ('askResumeAgent', '委派简历助手',
   (SELECT id FROM tool_category WHERE code = 'AGENT_DELEGATION' LIMIT 1),
   '把简历查询、解析、附件入库与任务进度查询委派给简历子 Agent', 1, 3),
  ('askRecruitFlowAgent', '委派招聘流程助手',
   (SELECT id FROM tool_category WHERE code = 'AGENT_DELEGATION' LIMIT 1),
   '把岗位、匹配结果、面试邀约查询委派给招聘流程子 Agent（只读）', 1, 4)
ON DUPLICATE KEY UPDATE
  tool_name = VALUES(tool_name),
  category_id = VALUES(category_id),
  description = VALUES(description),
  enabled = VALUES(enabled),
  sort = VALUES(sort);
