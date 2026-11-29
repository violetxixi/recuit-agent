-- V15: 注册「招聘流程」只读 Agent 工具（P0：A4 只读三件套）
-- 说明：
--   1) 本版本只登记只读工具：岗位列表、匹配结果列表、面试邀约列表；
--   2) tool_code 必须与 Java 侧 @Tool(name = "...") 严格一致；
--   3) 全部语句幂等，只新增/更新本版本涉及的数据，不改动历史分类与工具。
-- 依赖：V5（tool_category / agent_tool 表）

-- ---------- 1) 新增工具分类（招聘流程 → 岗位 / 匹配 / 面试） ----------
INSERT INTO tool_category (parent_id, code, name, sort, description) VALUES
  (NULL, 'RECRUIT_FLOW', '招聘流程', 30, '岗位、简历匹配与面试邀约相关的招聘流程工具'),
  (NULL, 'JOB',          '岗位管理',  1, '岗位 JD 的查询工具'),
  (NULL, 'MATCH',        '简历匹配',  2, '简历-岗位匹配结果的查询工具'),
  (NULL, 'INTERVIEW',    '面试邀约',  3, '面试邀约状态的查询工具')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

-- 子分类挂到「招聘流程」下（单独 UPDATE，避免依赖历史自增 id）
UPDATE tool_category child
  JOIN tool_category parent ON parent.code = 'RECRUIT_FLOW'
   SET child.parent_id = parent.id
 WHERE child.code IN ('JOB', 'MATCH', 'INTERVIEW');

-- ---------- 2) 播种只读工具元数据 ----------
INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort) VALUES
  ('listJobs', '查询岗位列表',
   (SELECT id FROM tool_category WHERE code = 'JOB' LIMIT 1),
   '按关键词查询当前用户的岗位 JD 列表，返回岗位 id 与摘要', 1, 1),
  ('listMatchResults', '查询匹配结果',
   (SELECT id FROM tool_category WHERE code = 'MATCH' LIMIT 1),
   '查询简历-岗位匹配结果，可按岗位过滤，返回总分与五维得分', 1, 1),
  ('listInterviewInvitations', '查询面试邀约',
   (SELECT id FROM tool_category WHERE code = 'INTERVIEW' LIMIT 1),
   '按状态查询面试邀约列表，返回候选人、状态、预约时间与会议链接', 1, 1)
ON DUPLICATE KEY UPDATE
  tool_name = VALUES(tool_name),
  category_id = VALUES(category_id),
  description = VALUES(description),
  enabled = VALUES(enabled),
  sort = VALUES(sort);
