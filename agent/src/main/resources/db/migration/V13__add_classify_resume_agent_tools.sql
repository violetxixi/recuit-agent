-- V13: 注册「邮件分类」「简历解析」两组 Agent 工具（工具目录 + 工具元数据）
-- 说明：
--   1) tool_category.code / agent_tool.tool_code 全局唯一，全部语句幂等，可重复执行；
--   2) agent_tool.tool_code 必须与 Java 侧 @Tool(name = "...") 严格一致；
--   3) 只新增/更新本版本涉及的数据，不改动 V5 播种的邮箱工具。
-- 依赖：V5（tool_category / agent_tool 表与邮箱工具种子数据）

-- ---------- 1) 新增工具分类 ----------
-- 邮件分类：挂在「邮箱工具(MAIL)」下，与邮件查询/邮件操作平级
INSERT INTO tool_category (parent_id, code, name, sort, description) VALUES
  (NULL, 'MAIL_CLASSIFY', '邮件分类', 3, '邮件自动分类结果的查询、详情、人工审核与效果统计')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

-- 简历工具顶级分类 + 简历解析子分类
INSERT INTO tool_category (parent_id, code, name, sort, description) VALUES
  (NULL, 'RESUME',       '简历工具', 20, '简历解析、详情查看与人工修正工具'),
  (NULL, 'RESUME_PARSE', '简历解析',  1, '简历列表、详情、重新解析与结构化字段人工修正')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

-- 父分类关联：单独 UPDATE，避免依赖历史自增 id
UPDATE tool_category child
  JOIN tool_category parent ON parent.code = 'MAIL'
   SET child.parent_id = parent.id
 WHERE child.code = 'MAIL_CLASSIFY';

UPDATE tool_category child
  JOIN tool_category parent ON parent.code = 'RESUME'
   SET child.parent_id = parent.id
 WHERE child.code = 'RESUME_PARSE';

-- ---------- 2) 播种工具元数据（tool_code 与 @Tool name 严格一致） ----------
INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort) VALUES
  ('listMailClassifications',     '查询邮件分类结果',
   (SELECT id FROM tool_category WHERE code = 'MAIL_CLASSIFY' LIMIT 1),
   '按状态分页查询当前用户的邮件自动分类结果，返回分类记录 id 与摘要', 1, 1),
  ('getMailClassificationDetail', '查看分类详情',
   (SELECT id FROM tool_category WHERE code = 'MAIL_CLASSIFY' LIMIT 1),
   '查看单条分类记录的邮件正文、AI 判定依据、置信度与命中规则', 1, 2),
  ('reviewMailClassification',    '人工审核分类结果',
   (SELECT id FROM tool_category WHERE code = 'MAIL_CLASSIFY' LIMIT 1),
   '对待审核记录确认是否简历，结果回流为标注数据', 1, 3),
  ('getMailClassifyStats',        '查看分类统计',
   (SELECT id FROM tool_category WHERE code = 'MAIL_CLASSIFY' LIMIT 1),
   '查询分类总数、自动通过/待审核/已审核数量与自动分类准确率', 1, 4),
  ('listResumes',                 '查询简历列表',
   (SELECT id FROM tool_category WHERE code = 'RESUME_PARSE' LIMIT 1),
   '按关键词与解析状态查询当前用户的简历列表', 1, 1),
  ('getResumeDetail',             '查看简历详情',
   (SELECT id FROM tool_category WHERE code = 'RESUME_PARSE' LIMIT 1),
   '查看单份简历的结构化字段与抽取原文', 1, 2),
  ('reparseResume',               '重新解析简历',
   (SELECT id FROM tool_category WHERE code = 'RESUME_PARSE' LIMIT 1),
   '重新抽取文件文本并刷新简历结构化字段', 1, 3),
  ('updateResumeFields',          '人工修正简历字段',
   (SELECT id FROM tool_category WHERE code = 'RESUME_PARSE' LIMIT 1),
   '人工补齐/修正简历结构化字段，解析失败的简历补齐后转为成功', 1, 4)
ON DUPLICATE KEY UPDATE
  tool_name = VALUES(tool_name),
  category_id = VALUES(category_id),
  description = VALUES(description),
  enabled = VALUES(enabled),
  sort = VALUES(sort);
