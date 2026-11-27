-- =====================================================================
-- 种子与演示数据（幂等，可重复执行）
-- 账号：admin / Admin@123（系统管理员）；hr01 / Admin@123；manager01 / Admin@123
-- 说明：password_hash 以 {plain} 开头时，应用启动后会自动替换为 BCrypt。
-- =====================================================================

-- ------------------------- 部门 / 角色 / 用户 -------------------------
INSERT INTO t_recruit_dept (id, tenant_id, parent_id, ancestors, dept_name, leader_user_id, order_num, status)
VALUES (1, 0, 0, '0', '招聘中心', 3, 1, 'ENABLED')
ON DUPLICATE KEY UPDATE dept_name = VALUES(dept_name);

INSERT INTO t_recruit_role (id, tenant_id, role_code, role_name, data_scope, status) VALUES
 (1, 0, 'recruit_hr',      '招聘 HR 专员', 'SELF',           'ENABLED'),
 (2, 0, 'recruit_manager', '招聘经理',     'DEPT_AND_CHILD', 'ENABLED'),
 (3, 0, 'recruit_admin',   '招聘管理员',   'ALL',            'ENABLED'),
 (4, 0, 'sys_admin',       '系统管理员',   'ALL',            'ENABLED'),
 (5, 0, 'agent_ops',       'Agent 运维',   'ALL',            'ENABLED'),
 (6, 0, 'auditor',         '审计员',       'ALL',            'ENABLED')
ON DUPLICATE KEY UPDATE role_name = VALUES(role_name), data_scope = VALUES(data_scope);

INSERT INTO t_recruit_user (id, tenant_id, username, nickname, password_hash, dept_id, status)
VALUES
 (1, 0, 'admin',     '系统管理员', '{plain}Admin@123', 1, 'ENABLED'),
 (2, 0, 'hr01',      '招聘专员小李', '{plain}Admin@123', 1, 'ENABLED'),
 (3, 0, 'manager01', '招聘经理老王', '{plain}Admin@123', 1, 'ENABLED')
ON DUPLICATE KEY UPDATE nickname = VALUES(nickname);

INSERT IGNORE INTO t_recruit_user_role (user_id, role_id) VALUES (1, 4), (2, 1), (3, 2);

-- ------------------------- 权限 / 菜单 -------------------------
INSERT INTO t_recruit_permission (id, perm_code, perm_name, perm_type, menu_id, parent_id, route_path, component, icon, order_num, status) VALUES
 (1000, 'recruit:menu:mail',       '邮箱账户',   'MENU', 1000, 0, '/mail/accounts', 'MailAccounts', 'Message',    1, 'ENABLED'),
 (1010, 'recruit:menu:email',      '邮件监理',   'MENU', 1010, 0, '/mails',         'Emails',       'Document',   2, 'ENABLED'),
 (1020, 'recruit:menu:resume',     '简历与候选人','MENU', 1020, 0, '/resumes',       'Resumes',      'User',       3, 'ENABLED'),
 (1030, 'recruit:menu:match',      '岗位与匹配', 'MENU', 1030, 0, '/matches',       'Matches',      'DataAnalysis', 4, 'ENABLED'),
 (1040, 'recruit:menu:invitation', '面试邀约',   'MENU', 1040, 0, '/invitations',   'Invitations',  'Calendar',   5, 'ENABLED'),
 (1060, 'recruit:menu:agent',      'Agent 治理', 'MENU', 1060, 0, '/agent/tools',   'AgentTools',   'Cpu',        6, 'ENABLED'),
 (1070, 'recruit:menu:task',       '任务中心',   'MENU', 1070, 0, '/tasks',         'Tasks',        'List',       7, 'ENABLED'),
 (1080, 'recruit:menu:audit',      '审计日志',   'MENU', 1080, 0, '/audit',         'Audit',        'Tickets',    8, 'ENABLED'),
 (1050, 'recruit:menu:approval',   '审批中心',   'MENU', 1050, 0, '/approvals',     'Approvals',    'Stamp',      9, 'ENABLED'),
 (1090, 'recruit:menu:agent-chat', 'Agent 对话', 'MENU', 1090, 0, '/agent/chat',    'AgentChat',    'ChatDotRound', 10, 'ENABLED')
ON DUPLICATE KEY UPDATE perm_name = VALUES(perm_name), route_path = VALUES(route_path);

INSERT INTO t_recruit_permission (id, perm_code, perm_name, perm_type, menu_id, parent_id, order_num, status) VALUES
 (1101, 'recruit:mail:list',       '查看邮箱账户', 'BUTTON', 1000, 1000, 1, 'ENABLED'),
 (1102, 'recruit:mail:authorize',  '授权邮箱',     'BUTTON', 1000, 1000, 2, 'ENABLED'),
 (1103, 'recruit:mail:edit',       '修改邮箱',     'BUTTON', 1000, 1000, 3, 'ENABLED'),
 (1104, 'recruit:mail:remove',     '删除邮箱',     'BUTTON', 1000, 1000, 4, 'ENABLED'),
 (1105, 'recruit:mail:sync',       '触发同步',     'BUTTON', 1000, 1000, 5, 'ENABLED'),

 (1111, 'recruit:email:list',      '查看邮件列表', 'BUTTON', 1010, 1010, 1, 'ENABLED'),
 (1112, 'recruit:email:query',     '查看邮件详情', 'BUTTON', 1010, 1010, 2, 'ENABLED'),
 (1113, 'recruit:email:edit',      '人工改判',     'BUTTON', 1010, 1010, 3, 'ENABLED'),

 (1121, 'recruit:resume:list',     '查看简历列表', 'BUTTON', 1020, 1020, 1, 'ENABLED'),
 (1122, 'recruit:resume:query',    '查看简历详情', 'BUTTON', 1020, 1020, 2, 'ENABLED'),
 (1123, 'recruit:resume:edit',     '编辑简历',     'BUTTON', 1020, 1020, 3, 'ENABLED'),
 (1124, 'recruit:resume:download', '下载附件',     'BUTTON', 1020, 1020, 4, 'ENABLED'),
 (1125, 'recruit:resume:confirm',  '复核确认',     'BUTTON', 1020, 1020, 5, 'ENABLED'),
 (1126, 'recruit:resume:remove',   '删除简历',     'BUTTON', 1020, 1020, 6, 'ENABLED'),

 (1131, 'recruit:jd:list',         '查看岗位',     'BUTTON', 1030, 1030, 1, 'ENABLED'),
 (1132, 'recruit:jd:query',        '岗位详情',     'BUTTON', 1030, 1030, 2, 'ENABLED'),
 (1133, 'recruit:jd:edit',         '维护岗位门槛', 'BUTTON', 1030, 1030, 3, 'ENABLED'),
 (1134, 'recruit:match:run',       '发起匹配',     'BUTTON', 1030, 1030, 4, 'ENABLED'),
 (1135, 'recruit:match:list',      '匹配列表',     'BUTTON', 1030, 1030, 5, 'ENABLED'),
 (1136, 'recruit:match:query',     '匹配报告',     'BUTTON', 1030, 1030, 6, 'ENABLED'),
 (1137, 'recruit:match:decide',    '人工决策',     'BUTTON', 1030, 1030, 7, 'ENABLED'),
 (1138, 'recruit:match:override',  '覆盖 AI 结论', 'BUTTON', 1030, 1030, 8, 'ENABLED'),

 (1141, 'recruit:invitation:list',    '邀约列表',   'BUTTON', 1040, 1040, 1, 'ENABLED'),
 (1142, 'recruit:invitation:query',   '邀约详情',   'BUTTON', 1040, 1040, 2, 'ENABLED'),
 (1143, 'recruit:invitation:draft',   '创建草稿',   'BUTTON', 1040, 1040, 3, 'ENABLED'),
 (1144, 'recruit:invitation:approve', '审批邀约',   'BUTTON', 1040, 1040, 4, 'ENABLED'),
 (1145, 'recruit:invitation:send',    '发送邀约',   'BUTTON', 1040, 1040, 5, 'ENABLED'),
 (1146, 'recruit:invitation:batch',   '批量发送',   'BUTTON', 1040, 1040, 6, 'ENABLED'),
 (1147, 'recruit:invitation:cancel',  '取消邀约',   'BUTTON', 1040, 1040, 7, 'ENABLED'),
 (1148, 'recruit:template:list',      '模板列表',   'BUTTON', 1040, 1040, 8, 'ENABLED'),
 (1149, 'recruit:template:edit',      '编辑模板',   'BUTTON', 1040, 1040, 9, 'ENABLED'),
 (1150, 'recruit:blacklist:list',     '黑名单列表', 'BUTTON', 1040, 1040, 10, 'ENABLED'),
 (1151, 'recruit:blacklist:edit',     '黑名单维护', 'BUTTON', 1040, 1040, 11, 'ENABLED'),

 (1161, 'recruit:agent:tool:list', '查看工具',   'BUTTON', 1060, 1060, 1, 'ENABLED'),
 (1162, 'recruit:agent:tool:edit', '注册发布工具','BUTTON', 1060, 1060, 2, 'ENABLED'),
 (1163, 'recruit:agent:invoke',    '调用工具',   'BUTTON', 1060, 1060, 3, 'ENABLED'),
 (1164, 'recruit:agent:approve',   '审批高风险调用','BUTTON', 1060, 1060, 4, 'ENABLED'),

 (1171, 'recruit:task:list',  '查看任务', 'BUTTON', 1070, 1070, 1, 'ENABLED'),
 (1172, 'recruit:task:retry', '重试任务', 'BUTTON', 1070, 1070, 2, 'ENABLED'),

 (1181, 'recruit:audit:list',   '查看审计', 'BUTTON', 1080, 1080, 1, 'ENABLED'),
 (1182, 'recruit:audit:query',  '审计详情', 'BUTTON', 1080, 1080, 2, 'ENABLED'),
 (1183, 'recruit:audit:export', '导出审计', 'BUTTON', 1080, 1080, 3, 'ENABLED'),

 (1191, 'recruit:config:query', '查看配置', 'BUTTON', 1080, 1080, 4, 'ENABLED'),
 (1192, 'recruit:config:edit',  '编辑配置', 'BUTTON', 1080, 1080, 5, 'ENABLED'),
 (1193, 'recruit:user:list',    '用户列表', 'BUTTON', 1080, 1080, 6, 'ENABLED'),
 (1194, 'recruit:user:edit',    '用户维护', 'BUTTON', 1080, 1080, 7, 'ENABLED'),
 (1195, 'recruit:role:list',    '角色列表', 'BUTTON', 1080, 1080, 8, 'ENABLED'),
 (1196, 'recruit:role:edit',    '角色维护', 'BUTTON', 1080, 1080, 9, 'ENABLED'),

 (1201, 'recruit:mcp:server:list', 'MCP Server 列表', 'BUTTON', 1060, 1060, 5, 'ENABLED'),
 (1202, 'recruit:mcp:edit',        'MCP 配置',        'BUTTON', 1060, 1060, 6, 'ENABLED'),
 (1203, 'recruit:mcp:log',         'MCP 调用日志',    'BUTTON', 1060, 1060, 7, 'ENABLED'),

 (1211, 'recruit:approval:list',   '查看审批',   'BUTTON', 1050, 1050, 1, 'ENABLED'),
 (1212, 'recruit:approval:handle', '处理审批',   'BUTTON', 1050, 1050, 2, 'ENABLED'),
 (1213, 'recruit:retention:purge', '数据留存清理','BUTTON', 1080, 1080, 10, 'ENABLED'),
 (1214, 'recruit:resume:ocr',      'OCR 识别',   'BUTTON', 1020, 1020, 7, 'ENABLED')
ON DUPLICATE KEY UPDATE perm_name = VALUES(perm_name);

-- 角色权限：系统管理员 = 全部
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 4, id FROM t_recruit_permission;

-- 招聘管理员：除系统级配置/IAM 外的全部
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 3, id FROM t_recruit_permission
WHERE perm_code NOT IN ('recruit:config:edit', 'recruit:user:list', 'recruit:user:edit',
                        'recruit:role:list', 'recruit:role:edit', 'recruit:mcp:edit');

-- 招聘经理
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 2, id FROM t_recruit_permission
WHERE perm_code IN (
 'recruit:menu:mail','recruit:menu:email','recruit:menu:resume','recruit:menu:match',
 'recruit:menu:invitation','recruit:menu:agent','recruit:menu:task','recruit:menu:audit',
 'recruit:mail:list','recruit:mail:sync','recruit:mail:edit',
 'recruit:email:list','recruit:email:query','recruit:email:edit',
 'recruit:resume:list','recruit:resume:query','recruit:resume:download','recruit:resume:confirm',
 'recruit:jd:list','recruit:jd:query',
 'recruit:match:run','recruit:match:list','recruit:match:query','recruit:match:decide','recruit:match:override',
 'recruit:invitation:list','recruit:invitation:query','recruit:invitation:draft',
 'recruit:invitation:approve','recruit:invitation:send','recruit:invitation:cancel',
 'recruit:template:list','recruit:blacklist:list',
 'recruit:agent:tool:list','recruit:agent:invoke','recruit:agent:approve',
 'recruit:task:list','recruit:task:retry','recruit:audit:list',
 'recruit:menu:approval','recruit:menu:agent-chat','recruit:approval:list','recruit:approval:handle',
 'recruit:invitation:batch');

-- 招聘 HR 专员
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 1, id FROM t_recruit_permission
WHERE perm_code IN (
 'recruit:menu:mail','recruit:menu:email','recruit:menu:resume','recruit:menu:match',
 'recruit:menu:invitation','recruit:menu:agent','recruit:menu:task',
 'recruit:mail:list','recruit:mail:authorize','recruit:mail:edit','recruit:mail:sync',
 'recruit:email:list','recruit:email:query','recruit:email:edit',
 'recruit:resume:list','recruit:resume:query','recruit:resume:edit','recruit:resume:download','recruit:resume:confirm','recruit:resume:ocr',
 'recruit:jd:list','recruit:jd:query',
 'recruit:match:run','recruit:match:list','recruit:match:query','recruit:match:decide',
 'recruit:invitation:list','recruit:invitation:query','recruit:invitation:draft',
 'recruit:invitation:send','recruit:invitation:cancel','recruit:template:list',
 'recruit:agent:tool:list','recruit:agent:invoke','recruit:task:list',
 'recruit:menu:approval','recruit:menu:agent-chat','recruit:approval:list',
 'recruit:approval:handle','recruit:invitation:batch');

-- Agent 运维
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 5, id FROM t_recruit_permission
WHERE perm_code IN (
 'recruit:menu:agent','recruit:menu:task','recruit:menu:audit',
 'recruit:agent:tool:list','recruit:agent:tool:edit','recruit:agent:invoke','recruit:agent:approve',
 'recruit:mcp:server:list','recruit:mcp:edit','recruit:mcp:log',
 'recruit:task:list','recruit:task:retry',
 'recruit:menu:approval','recruit:approval:list','recruit:approval:handle',
 'recruit:audit:list','recruit:audit:query','recruit:config:query');

-- 审计员（只读）
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 6, id FROM t_recruit_permission
WHERE perm_code IN (
 'recruit:menu:email','recruit:menu:audit','recruit:menu:task','recruit:menu:agent',
 'recruit:email:list','recruit:audit:list','recruit:audit:query','recruit:audit:export',
 'recruit:agent:tool:list','recruit:mcp:log','recruit:task:list');

-- ------------------------- 业务配置（附录 D） -------------------------
INSERT INTO t_recruit_config (id, config_key, config_value, value_type, group_code, description, editable_perm) VALUES
 (1,  'mail.sync.interval.minutes',      '5',       'INT',  'MAIL',   '账户同步间隔（分钟）', 'recruit:config:edit'),
 (2,  'mail.sync.batch.size',            '200',     'INT',  'MAIL',   '单批拉取封数', 'recruit:config:edit'),
 (3,  'mail.sync.max.attachment.mb',     '25',      'INT',  'MAIL',   '单附件上限（MB）', 'recruit:config:edit'),
 (4,  'mail.classify.threshold.high',    '0.75',    'STRING','MAIL',  '高置信度阈值', 'recruit:config:edit'),
 (5,  'mail.classify.threshold.low',     '0.45',    'STRING','MAIL',  '低置信度阈值', 'recruit:config:edit'),
 (6,  'resume.parse.timeout.seconds',    '60',      'INT',  'RESUME', '简历解析超时', 'recruit:config:edit'),
 (7,  'resume.parse.retry.max',          '2',       'INT',  'RESUME', '解析重试次数', 'recruit:config:edit'),
 (8,  'resume.confidence.threshold',     '0.70',    'STRING','RESUME','字段置信度复核阈值', 'recruit:config:edit'),
 (9,  'match.weight.skill',              '0.35',    'STRING','MATCH', '技能权重', 'recruit:config:edit'),
 (10, 'match.weight.experience',         '0.30',    'STRING','MATCH', '经验权重', 'recruit:config:edit'),
 (11, 'match.weight.education',          '0.15',    'STRING','MATCH', '学历权重', 'recruit:config:edit'),
 (12, 'match.weight.project',            '0.10',    'STRING','MATCH', '项目权重', 'recruit:config:edit'),
 (13, 'match.weight.stability',          '0.10',    'STRING','MATCH', '稳定性权重', 'recruit:config:edit'),
 (14, 'match.threshold.advance',         '80',      'INT',  'MATCH', '建议推进阈值', 'recruit:config:edit'),
 (15, 'match.threshold.reject',          '60',      'INT',  'MATCH', '建议不推进阈值', 'recruit:config:edit'),
 (16, 'invite.batch.threshold',          '20',      'INT',  'INVITE','批量发送阈值', 'recruit:config:edit'),
 (17, 'invite.duplicate.window.days',    '7',       'INT',  'INVITE','重复邀约拦截窗口（天）', 'recruit:config:edit'),
 (18, 'invite.retry.delays.minutes',     '1,5,15',  'STRING','INVITE','发信重试退避（分钟）', 'recruit:config:edit'),
 (19, 'invite.retry.max',                '3',       'INT',  'INVITE','发信最大重试', 'recruit:config:edit'),
 (20, 'tool.timeout.default.seconds',    '30',      'INT',  'AGENT', '工具默认超时', 'recruit:config:edit'),
 (21, 'tool.approval.timeout.hours',     '24',      'INT',  'AGENT', '审批超时（小时）', 'recruit:config:edit'),
 (22, 'llm.max.concurrency',             '8',       'INT',  'AGENT', 'LLM 并发闸门', 'recruit:config:edit'),
 (23, 'retention.mail.months',           '24',      'INT',  'MAIL',  '邮件保留月数', 'recruit:config:edit'),
 (24, 'retention.resume.months',         '12',      'INT',  'RESUME','简历原文保留月数', 'recruit:config:edit'),
 (25, 'retention.audit.months',          '36',      'INT',  'AGENT', '审计保留月数', 'recruit:config:edit'),
 (26, 'send.enabled',                    'true',    'BOOL', 'INVITE','全局发信开关', 'recruit:config:edit'),
 (27, 'sync.enabled',                    'true',    'BOOL', 'MAIL',  '全局同步开关', 'recruit:config:edit'),
 (28, 'mail.oauth.enabled',              'false',   'BOOL', 'MAIL',  'OAuth2 邮箱授权开关', 'recruit:config:edit'),
 (29, 'ocr.enabled',                     'false',   'BOOL', 'RESUME','图片简历 OCR 开关', 'recruit:config:edit'),
 (30, 'retention.purge.batch',           '500',     'INT',  'AGENT', '留存清理单批条数', 'recruit:config:edit'),
 (31, 'approval.timeout.hours',          '24',      'INT',  'AGENT', '审批超时（小时）', 'recruit:config:edit')
ON DUPLICATE KEY UPDATE config_value = VALUES(config_value), description = VALUES(description);

-- ------------------------- 邀约模板 -------------------------
INSERT INTO t_recruit_invitation_template (id, template_code, template_name, subject_tpl, body_tpl, variables_json, is_default, status)
VALUES (1, 'TPL_INTERVIEW_DEFAULT', '默认面试邀约',
 '【面试邀请】${jobTitle} - ${candidateName}',
 '<p>${candidateName} 您好：</p><p>感谢您对 <b>${jobTitle}</b> 岗位的关注。我们诚挚邀请您参加面试：</p><ul><li>时间：${interviewTime}</li><li>形式：${interviewMode}</li><li>地点/链接：${location}</li><li>面试官：${interviewer}</li></ul><p>如时间不便，请直接回复本邮件，我们会尽快与您协调。</p><p>${companyName} 招聘团队</p>',
 '{"candidateName":"张三","jobTitle":"Java 开发工程师","interviewTime":"2026-12-01 14:00","interviewMode":"VIDEO","location":"腾讯会议 123-456","interviewer":"王经理","companyName":"示例科技"}',
 '1', 'ENABLED')
ON DUPLICATE KEY UPDATE subject_tpl = VALUES(subject_tpl), body_tpl = VALUES(body_tpl), is_default = '1';

-- ------------------------- Prompt 模板 -------------------------
INSERT INTO t_recruit_prompt_template (id, template_code, scene, version, system_prompt, user_prompt, output_schema, model_params, status, published_time)
VALUES
 (1, 'RESUME_PARSE', 'RESUME_PARSE', 'v1.0.0',
  '你是招聘简历解析助手。请从简历文本中抽取结构化字段，只能依据原文，不得编造。输出 JSON。',
  '请解析以下简历文本，输出字段：name, phone, email, city, jobIntention, yearsOfExperience, highestDegree, school, skills(数组), education(数组), work(数组), project(数组), confidence(0-1)。\n---\n${resumeText}',
  '{"type":"object","required":["name","confidence"],"properties":{"name":{"type":"string"},"phone":{"type":"string"},"email":{"type":"string"},"skills":{"type":"array","items":{"type":"string"}},"confidence":{"type":"number"}}}',
  '{"temperature":0.1,"response_format":{"type":"json_object"}}', 'ACTIVE', CURRENT_TIMESTAMP(3)),
 (2, 'MATCH_SCORE', 'MATCH_SCORE', 'v1.0.0',
  '你是资深招聘评估专家。请依据 JD 与简历原文，按技能、经验、学历、项目、稳定性五个维度评分（0-100），并给出证据片段。不得编造简历中不存在的信息。',
  '岗位 JD：\n${jdText}\n\n简历内容：\n${resumeText}\n\n请输出 JSON：{"dimensions":[{"code":"SKILL","score":0}],"strengths":[],"gaps":[],"evidence":[{"field":"","text":"","source":"RESUME|JD"}]}',
  '{"type":"object","required":["dimensions","strengths","gaps"],"properties":{"dimensions":{"type":"array"},"strengths":{"type":"array"},"gaps":{"type":"array"},"evidence":{"type":"array"}}}',
  '{"temperature":0.2,"response_format":{"type":"json_object"}}', 'ACTIVE', CURRENT_TIMESTAMP(3))
ON DUPLICATE KEY UPDATE system_prompt = VALUES(system_prompt), user_prompt = VALUES(user_prompt), status = 'ACTIVE';

-- ------------------------- 内置 Agent 工具（8 个） -------------------------
INSERT INTO t_recruit_agent_tool
 (id, tool_code, tool_name, description, module, tool_type, risk_level, param_schema, required_permission,
  approval_policy, rate_limit_per_min, daily_quota, timeout_ms, idempotent, sandbox_policy, status, version, published_time)
VALUES
 (1, 'recruit.mail.search', '查询邮件', '按关键词、分类状态、时间范围检索招聘邮件，只返回脱敏后的摘要。', 'mail', 'INTERNAL', 'L0',
  '{"type":"object","properties":{"keyword":{"type":"string"},"classifyStatus":{"type":"string"},"limit":{"type":"integer","minimum":1,"maximum":50}}}',
  'recruit:email:list', 'NONE', 60, 1000, 10000, '1', '{"readOnly":true,"maxRows":50}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (2, 'recruit.mail.detail', '邮件详情', '查询单封邮件的处理时间线与分类信息（正文摘要）。', 'mail', 'INTERNAL', 'L0',
  '{"type":"object","required":["mailId"],"properties":{"mailId":{"type":"integer"}}}',
  'recruit:email:query', 'NONE', 60, 1000, 10000, '1', '{"readOnly":true,"maxRows":1}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (3, 'recruit.resume.get', '查询简历', '按候选人姓名或简历 ID 查询结构化简历（联系方式脱敏）。', 'resume', 'INTERNAL', 'L0',
  '{"type":"object","properties":{"resumeId":{"type":"integer"},"candidateName":{"type":"string"}}}',
  'recruit:resume:query', 'NONE', 60, 1000, 10000, '1', '{"readOnly":true,"maxRows":5}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (4, 'recruit.candidate.search', '候选人检索', '按关键词、城市、状态检索候选人（联系方式脱敏）。', 'resume', 'INTERNAL', 'L0',
  '{"type":"object","properties":{"keyword":{"type":"string"},"city":{"type":"string"},"status":{"type":"string"},"limit":{"type":"integer","maximum":50}}}',
  'recruit:resume:list', 'NONE', 60, 1000, 10000, '1', '{"readOnly":true,"maxRows":50}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (5, 'recruit.match.report', '查询匹配报告', '查询单条匹配记录的维度分、证据与决策状态。', 'match', 'INTERNAL', 'L0',
  '{"type":"object","required":["matchId"],"properties":{"matchId":{"type":"integer"},"jobId":{"type":"integer"},"decision":{"type":"string"},"limit":{"type":"integer","maximum":50}}}',
  'recruit:match:query', 'NONE', 60, 1000, 10000, '1', '{"readOnly":true,"maxRows":50}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (6, 'recruit.match.run', '发起匹配', '对指定简历与岗位执行匹配评分，生成匹配记录。', 'match', 'INTERNAL', 'L1',
  '{"type":"object","required":["jobId"],"properties":{"resumeId":{"type":"integer"},"resumeIds":{"type":"array","items":{"type":"integer"}},"jobId":{"type":"integer"},"force":{"type":"boolean"}}}',
  'recruit:match:run', 'NONE', 30, 500, 60000, '0', '{"readOnly":false,"maxRows":1}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (7, 'recruit.invitation.createDraft', '生成邀约草稿', '基于匹配记录与模板生成面试邀约草稿，不发送。', 'invite', 'INTERNAL', 'L1',
  '{"type":"object","required":["matchId","interviewTime"],"properties":{"matchId":{"type":"integer"},"interviewTime":{"type":"string"},"interviewMode":{"type":"string"},"location":{"type":"string"},"interviewer":{"type":"string"},"templateId":{"type":"integer"}}}',
  'recruit:invitation:draft', 'NONE', 30, 500, 30000, '0', '{"readOnly":false,"maxRows":1}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (8, 'recruit.invitation.submit', '提交邀约审批', '将邀约草稿提交审批，需审批人确认（不发送）。', 'invite', 'INTERNAL', 'L2',
  '{"type":"object","required":["invitationId"],"properties":{"invitationId":{"type":"integer"}}}',
  'recruit:invitation:draft', 'SINGLE', 10, 200, 30000, '0', '{"readOnly":false,"maxRows":1}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (9, 'recruit.invitation.send', '发送邀约', '发送已审批通过的面试邀约邮件（外发，需审批）。', 'invite', 'INTERNAL', 'L2',
  '{"type":"object","required":["invitationId"],"properties":{"invitationId":{"type":"integer"}}}',
  'recruit:invitation:send', 'SINGLE', 10, 200, 30000, '1', '{"readOnly":false,"maxRows":1,"egress":["smtp"]}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3)),
 (10, 'recruit.task.status', '任务状态查询', '查询异步任务的进度与错误摘要。', 'task', 'INTERNAL', 'L0',
  '{"type":"object","required":["taskId"],"properties":{"taskId":{"type":"integer"}}}',
  'recruit:task:list', 'NONE', 60, 1000, 10000, '1', '{"readOnly":true,"maxRows":1}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3))
ON DUPLICATE KEY UPDATE tool_code = VALUES(tool_code), tool_name = VALUES(tool_name), description = VALUES(description),
  risk_level = VALUES(risk_level), param_schema = VALUES(param_schema), required_permission = VALUES(required_permission),
  approval_policy = VALUES(approval_policy), rate_limit_per_min = VALUES(rate_limit_per_min),
  daily_quota = VALUES(daily_quota), status = 'PUBLISHED';

-- ------------------------- 演示业务数据 -------------------------
INSERT INTO t_recruit_mail_account
 (id, account_email, display_name, owner_user_id, dept_id, auth_type, imap_host, imap_port, imap_ssl, folder,
  status, consent_version, consent_time, last_sync_status)
VALUES (1, 'hr@demo.local', '演示招聘邮箱', 2, 1, 'IMAP', 'fake.imap.local', 993, '1', 'INBOX',
  'ENABLED', 'v1.0', CURRENT_TIMESTAMP(3), NULL)
ON DUPLICATE KEY UPDATE display_name = VALUES(display_name);

INSERT INTO t_recruit_job (id, job_code, title, dept_id, city, job_type, jd_text, requirements_json, headcount, owner_user_id, status, version, publish_time)
VALUES (1, 'JOB-JAVA-001', 'Java 开发工程师', 1, '上海', 'FULL_TIME',
 '岗位职责：负责招聘平台后端服务设计与开发；参与高并发、分布式系统建设。\n任职要求：本科及以上学历，3 年以上 Java 开发经验；熟悉 Spring Boot、Spring Cloud、MySQL、Redis、消息队列；有高并发项目经验优先。',
 '{"skills":["Java","Spring Boot","Spring Cloud","MySQL","Redis","RabbitMQ"],"degree":"本科","minYears":3,"city":"上海"}',
 2, 2, 'OPEN', 3, CURRENT_TIMESTAMP(3))
ON DUPLICATE KEY UPDATE title = VALUES(title), jd_text = VALUES(jd_text);

INSERT INTO t_recruit_jd_setting (id, job_id, owner_user_id, dept_id, recommend_score, hold_score, degree_required, min_years, city_required, skills_required, hard_filter_enabled, default_template_id, enabled)
VALUES (1, 1, 2, 1, 80, 60, '本科', 3.0, '上海',
 '["Java","Spring Boot","MySQL","Redis"]', '1', 1, '1')
ON DUPLICATE KEY UPDATE skills_required = VALUES(skills_required);

INSERT INTO t_recruit_candidate
 (id, name, phone_mask, email_mask, gender, city, current_company, current_title, years_of_experience,
  highest_degree, school, major, skill_tags, job_intention, expected_salary, resume_source, owner_user_id, dept_id, status)
VALUES (1, '张三', '138****1234', 'z***@mail.com', '男', '上海', '某支付科技公司', '高级 Java 工程师', 5.0,
 '本科', '华东理工大学', '计算机科学与技术', '["Java","Spring Cloud","MySQL","Redis","高并发"]',
 'Java 开发工程师', '30-40K', 'MAIL', 2, 1, 'SCREENING')
ON DUPLICATE KEY UPDATE name = VALUES(name), current_company = VALUES(current_company);

INSERT INTO t_recruit_resume
 (id, candidate_id, mail_id, source_type, version_no, is_current, parse_status, name, phone_mask, email_mask, city,
  job_intention, education_json, work_json, project_json, skill_tags, confidence_json, evidence_json,
  raw_text, model_name, prompt_version, parse_time)
VALUES (1, 1, 1, 'MAIL_ATTACHMENT', 1, '1', 'SUCCESS', '张三', '138****1234', 'z***@mail.com', '上海',
 'Java 开发工程师',
 '[{"school":"华东理工大学","major":"计算机科学与技术","degree":"本科","start":"2014-09","end":"2018-06"}]',
 '[{"company":"某支付科技公司","title":"高级 Java 工程师","start":"2021-03","current":true,"description":"负责支付网关重构，QPS 提升 3 倍"}]',
 '[{"name":"支付网关重构","role":"技术负责人","description":"基于 Spring Cloud 重构支付网关，支撑 2 万 QPS"}]',
 '["Java","Spring Boot","Spring Cloud","MySQL","Redis","RabbitMQ"]',
 '{"name":0.98,"phone":0.95,"email":0.96,"skills":0.88}',
 '[{"field":"skill","text":"负责支付网关重构，QPS 提升 3 倍","source":"RESUME","offset":0}]',
 '张三，男，5 年 Java 后端开发经验，熟悉 Spring Cloud、MySQL、Redis，主导支付网关重构。',
 'rule-based', 'RESUME_PARSE@v1.0.0', CURRENT_TIMESTAMP(3))
ON DUPLICATE KEY UPDATE name = VALUES(name), parse_status = 'SUCCESS';

INSERT INTO t_recruit_mail_message
 (id, account_id, message_id, uid, subject, from_addr, from_name, to_addr, sent_time, received_time,
  body_text, has_attachment, classify_status, classify_confidence, classify_reason, job_id, candidate_id)
VALUES
 (1, 1, '<demo-001@mail.com>', 101, '应聘 Java 开发工程师 - 张三', 'zhangsan@mail.com', '张三', 'hr@demo.local',
  DATE_SUB(NOW(3), INTERVAL 2 DAY), DATE_SUB(NOW(3), INTERVAL 2 DAY),
  '您好，附件为我的简历，期望应聘 Java 开发工程师岗位，谢谢。', '1', 'PARSED', 0.930,
  '主题含“应聘”+ 附件为 PDF 简历', 1, 1),
 (2, 1, '<demo-002@mail.com>', 102, '简历投递：Java 后端 5 年 - 李四', 'lisi@mail.com', '李四', 'hr@demo.local',
  DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_SUB(NOW(3), INTERVAL 1 DAY),
  '附件是我的简历，麻烦查收。', '1', 'RESUME', 0.880, '主题含“简历投递”', NULL, NULL),
 (3, 1, '<demo-003@mail.com>', 103, '关于面试安排的咨询', 'wangwu@mail.com', '王五', 'hr@demo.local',
  DATE_SUB(NOW(3), INTERVAL 5 HOUR), DATE_SUB(NOW(3), INTERVAL 5 HOUR),
  '您好，请问上次面试结果什么时候可以反馈？', '0', 'NEED_REVIEW', 0.520, '无简历附件，语义不明确，转人工', NULL, NULL)
ON DUPLICATE KEY UPDATE subject = VALUES(subject);

INSERT INTO t_recruit_match
 (id, resume_id, candidate_id, job_id, jd_version, match_score, ai_conclusion, dimension_json, evidence_json,
  strengths_json, gaps_json, decision, model_name, prompt_version, input_hash, degraded, elapsed_ms)
VALUES (1, 1, 1, 1, 3, 86.50, 'RECOMMEND',
 '[{"code":"SKILL","name":"技能匹配","score":92,"weight":0.35},{"code":"EXPERIENCE","name":"经验匹配","score":85,"weight":0.30},{"code":"EDUCATION","name":"学历匹配","score":80,"weight":0.15},{"code":"PROJECT","name":"项目匹配","score":84,"weight":0.10},{"code":"STABILITY","name":"稳定性","score":78,"weight":0.10}]',
 '[{"field":"skill","text":"主导支付网关重构，QPS 提升 3 倍","source":"RESUME","offset":0},{"field":"skill","text":"岗位要求：熟悉分布式与高并发","source":"JD","offset":0}]',
 '["5 年 Java 后端经验","熟悉 Spring Cloud 与高并发"]',
 '["无金融行业经验"]',
 'PENDING', 'rule-based', 'MATCH_SCORE@v1.0.0', 'demo-hash-001', '0', 12)
ON DUPLICATE KEY UPDATE match_score = VALUES(match_score);

INSERT INTO t_recruit_invitation
 (id, match_id, candidate_id, job_id, account_id, template_id, to_email, subject, body_snapshot,
  interview_time, interview_mode, location, interviewer, status, create_by)
VALUES (1, 1, 1, 1, 1, 1, 'zhangsan@mail.com', '【面试邀请】Java 开发工程师 - 张三',
 '<p>张三 您好：</p><p>邀请您参加 Java 开发工程师岗位面试。</p>',
 DATE_ADD(NOW(3), INTERVAL 3 DAY), 'VIDEO', '腾讯会议 123-456', '招聘经理老王', 'DRAFT', 2)
ON DUPLICATE KEY UPDATE subject = VALUES(subject);

-- 已发送邀约（用于演示候选人只读确认页）
INSERT INTO t_recruit_invitation
 (id, match_id, candidate_id, job_id, account_id, template_id, to_email, subject, body_snapshot,
  interview_time, interview_mode, location, interviewer, status, sent_time, confirm_token,
  response_status, create_by)
VALUES (2, 1, 1, 1, 1, 1, 'zhangsan@mail.com', '【面试邀请】Java 开发工程师 - 张三',
 '<p>张三 您好：</p><p>邀请您参加 Java 开发工程师岗位面试，请确认是否参加。</p>',
 DATE_ADD(NOW(3), INTERVAL 4 DAY), 'VIDEO', '腾讯会议 123-456', '招聘经理老王', 'SENT',
 DATE_SUB(NOW(3), INTERVAL 1 HOUR), 'demo-confirm-token-0001', 'PENDING', 2)
ON DUPLICATE KEY UPDATE subject = VALUES(subject), confirm_token = VALUES(confirm_token);
