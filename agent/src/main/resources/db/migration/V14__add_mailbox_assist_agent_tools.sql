-- V14: 注册「邮箱概览 / 同步邮件列表 / 立即分类」三个聊天 Agent 工具
-- 说明：
--   1) tool_code 必须与 Java 侧 @Tool(name = "...") 严格一致，全部语句幂等；
--   2) listUserMailboxes / listMailboxMails 归入新子分类「邮箱与邮件概览」，挂在「邮箱工具(MAIL)」下；
--   3) classifyMail 归入 V13 已有的「邮件分类(MAIL_CLASSIFY)」分类。
-- 依赖：V5（tool_category / agent_tool 表）、V13（MAIL_CLASSIFY 分类）

-- ---------- 1) 新增工具分类 ----------
INSERT INTO tool_category (parent_id, code, name, sort, description) VALUES
  (NULL, 'MAIL_ASSIST', '邮箱与邮件概览', 4,
   '查看用户绑定的邮箱与各邮箱已同步的邮件，支持选取邮件立即做简历分类')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

-- 父分类关联：单独 UPDATE，避免依赖历史自增 id
UPDATE tool_category child
  JOIN tool_category parent ON parent.code = 'MAIL'
   SET child.parent_id = parent.id
 WHERE child.code = 'MAIL_ASSIST';

-- ---------- 2) 播种工具元数据（tool_code 与 @Tool name 严格一致） ----------
INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort) VALUES
  ('listUserMailboxes', '查询用户邮箱列表',
   (SELECT id FROM tool_category WHERE code = 'MAIL_ASSIST' LIMIT 1),
   '查询当前用户的绑定邮箱、默认标记、IMAP 配置状态、同步状态与已同步邮件数', 1, 1),
  ('listMailboxMails', '查询邮箱同步邮件',
   (SELECT id FROM tool_category WHERE code = 'MAIL_ASSIST' LIMIT 1),
   '按邮箱分页查询已同步邮件，返回 mailId、主题、发件人、附件名与分类状态', 1, 2),
  ('classifyMail', '立即分类指定邮件',
   (SELECT id FROM tool_category WHERE code = 'MAIL_CLASSIFY' LIMIT 1),
   '对指定同步邮件执行简历分类并返回判定详情（幂等，不覆盖人工审核）', 1, 5)
ON DUPLICATE KEY UPDATE
  tool_name = VALUES(tool_name),
  category_id = VALUES(category_id),
  description = VALUES(description),
  enabled = VALUES(enabled),
  sort = VALUES(sort);
