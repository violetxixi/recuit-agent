-- ============================================================================
-- V26: 招聘流程执行类工具注册
-- 1) analyzeResume：简历结构化分析（只读）
-- 2) runResumeMatch：发起简历-岗位匹配（写操作，结果落库，达阈值自动邀约）
-- 3) sendInterviewInvitation：发送面试邀约邮件（写操作，真实发信）
-- 代码侧唯一真源仍是 com.recruit.tool.support.AgentToolCatalog，本脚本负责数据库侧一致性。
-- 依赖：V5（tool_category / agent_tool）、V20（工具治理元数据列）
-- ============================================================================

INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort,
                        risk_level, write_operation, need_confirm, timeout_ms) VALUES
  ('analyzeResume', '简历结构化分析',
   (SELECT id FROM tool_category WHERE code = 'RESUME_PARSE' LIMIT 1),
   '输出字段完整度、缺失项、技能清单与匹配/邀约准备度建议（只读）', 1, 6, 'L0', 0, 0, 10000),
  ('runResumeMatch', '发起简历岗位匹配',
   (SELECT id FROM tool_category WHERE code = 'MATCH' LIMIT 1),
   '按岗位执行五维匹配评分并落库，评分达阈值时自动发起邀约（写操作，需确认）', 1, 2, 'L1', 1, 1, 60000),
  ('sendInterviewInvitation', '发送面试邀约',
   (SELECT id FROM tool_category WHERE code = 'INTERVIEW' LIMIT 1),
   '向候选人发送面试邀约邮件，支持视频/现场与可选时间段（写操作，需确认）', 1, 2, 'L2', 1, 1, 60000)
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
