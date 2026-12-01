-- ============================================================================
-- V29: 聊天附件读取工具注册
-- 1) tool_category：新增顶级分类 CHAT_FILE（聊天附件）
-- 2) agent_tool：播种 listChatAttachments / readChatAttachment 两个只读工具
-- 代码侧唯一真源仍是 com.recruit.tool.support.AgentToolCatalog，本脚本负责数据库侧一致性。
-- 依赖：V5（tool_category / agent_tool）、V20（工具治理元数据列）、V28（chat_attachment 表）
-- ============================================================================

-- ---------- 1) 工具分类 ----------
INSERT INTO tool_category (parent_id, code, name, sort, description) VALUES
  (NULL, 'CHAT_FILE', '聊天附件', 40, '查询并读取用户在会话中上传的附件文本')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

-- ---------- 2) 工具元数据 ----------
INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort,
                        risk_level, write_operation, need_confirm, timeout_ms) VALUES
  ('listChatAttachments', '查询聊天附件',
   (SELECT id FROM tool_category WHERE code = 'CHAT_FILE' LIMIT 1),
   '按文件名与时间查询当前用户上传过的聊天附件，返回附件 id、类型、大小与内容摘要（只读）', 1, 1, 'L0', 0, 0, 10000),
  ('readChatAttachment', '读取聊天附件内容',
   (SELECT id FROM tool_category WHERE code = 'CHAT_FILE' LIMIT 1),
   '按附件 id 读取抽取文本，支持 offset/maxChars 分段读取长文档（只读）', 1, 2, 'L0', 0, 0, 10000)
ON DUPLICATE KEY UPDATE
  tool_name = VALUES(tool_name),
  category_id = VALUES(category_id),
  description = VALUES(description),
  enabled = VALUES(enabled),
  sort = VALUES(sort),
  risk_level = VALUES(risk_level),
  write_operation = VALUES(write_operation),
  need_confirm = VALUES(need_confirm),
  timeout_ms = VALUES(timeout_ms);
