-- ============================================================================
-- V22: Agent 路由黄金用例（P3）
-- 1) agent_eval_case 保存"用户输入 → 期望工具 → 所属域"的离线用例；
-- 2) 种子用例覆盖邮件 / 分类 / 简历 / 招聘流程 / 任务五个域；
-- 3) 用例只校验"路由是否把正确域的工具下发给模型"，不调用 LLM，可在任意环境离线跑。
-- ============================================================================

CREATE TABLE IF NOT EXISTS agent_eval_case (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  case_code VARCHAR(64) NOT NULL COMMENT '用例编码，全局唯一',
  `domain` VARCHAR(32) NOT NULL COMMENT '期望业务域：MAIL/CLASSIFY/RESUME/RECRUIT_FLOW/TASK',
  input_text VARCHAR(500) NOT NULL COMMENT '用户输入',
  expected_tool VARCHAR(64) NOT NULL COMMENT '期望工具编码（与 @Tool(name) 一致）',
  enabled TINYINT NOT NULL DEFAULT 1 COMMENT '1=启用，0=停用',
  remark VARCHAR(255) NULL COMMENT '备注',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_eval_case_code (case_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Agent 路由黄金用例';

INSERT INTO agent_eval_case (case_code, `domain`, input_text, expected_tool, enabled, remark) VALUES
-- ---------- 邮件域 ----------
('MAIL-001', 'MAIL', '帮我看看最新邮件', 'listMails', 1, '实时邮件列表'),
('MAIL-002', 'MAIL', '搜索一下发票相关的邮件', 'searchMails', 1, '邮件搜索'),
('MAIL-003', 'MAIL', '打开第一封邮件的详情', 'getMailDetail', 1, '邮件详情'),
('MAIL-004', 'MAIL', '把第一封邮件标记为已读', 'markMailRead', 1, '写操作：标记已读'),
('MAIL-005', 'MAIL', '收件箱里有什么新邮件', 'listMails', 1, '收件箱概览'),
('MAIL-006', 'MAIL', '按发件人搜索张总的邮件', 'searchMails', 1, '按发件人搜索'),
('MAIL-007', 'MAIL', '看看第二封邮件内容', 'getMailDetail', 1, '邮件正文'),
('MAIL-008', 'MAIL', '把刚才那封邮件标记为未读', 'markMailUnread', 1, '写操作：标记未读'),
('MAIL-009', 'MAIL', '列出我的收件箱', 'listMails', 1, '收件箱列表'),
('MAIL-010', 'MAIL', '搜索主题包含报价的邮件', 'searchMails', 1, '按主题搜索'),
-- ---------- 分类域 ----------
('CLS-001', 'CLASSIFY', '我有哪些邮箱', 'listUserMailboxes', 1, '邮箱概览'),
('CLS-002', 'CLASSIFY', '看看已同步的邮件列表', 'listMailboxMails', 1, '本地邮件列表'),
('CLS-003', 'CLASSIFY', '查看最近的邮件分类结果', 'listMailClassifications', 1, '分类列表'),
('CLS-004', 'CLASSIFY', '审核一下待处理的邮件分类', 'reviewMailClassification', 1, '写操作：人工审核'),
('CLS-005', 'CLASSIFY', '看一下邮件分类统计', 'getMailClassifyStats', 1, '分类统计'),
('CLS-006', 'CLASSIFY', '查看这条分类的判定依据', 'getMailClassificationDetail', 1, '分类详情'),
('CLS-007', 'CLASSIFY', '列出我绑定的邮箱', 'listUserMailboxes', 1, '邮箱绑定列表'),
('CLS-008', 'CLASSIFY', '本地已经同步了哪些邮件', 'listMailboxMails', 1, '本地同步结果'),
('CLS-009', 'CLASSIFY', '列出待审核的分类', 'listMailClassifications', 1, '待审核列表'),
('CLS-010', 'CLASSIFY', '分类准确率怎么样', 'getMailClassifyStats', 1, '分类统计口语化'),
-- ---------- 简历域 ----------
('RES-001', 'RESUME', '看看我的简历列表', 'listResumes', 1, '简历列表'),
('RES-002', 'RESUME', '查看张三的简历详情', 'getResumeDetail', 1, '简历详情'),
('RES-003', 'RESUME', '重新解析张三的简历', 'reparseResume', 1, '写操作：重新解析'),
('RES-004', 'RESUME', '修正简历里的姓名字段', 'updateResumeFields', 1, '写操作：人工修正'),
('RES-005', 'RESUME', '把邮件里的简历附件导入简历库', 'importResumeFromMail', 1, '跨域：邮件附件入库'),
('RES-006', 'RESUME', '列出所有简历', 'listResumes', 1, '简历列表口语化'),
('RES-007', 'RESUME', '打开这份简历看看工作经历', 'getResumeDetail', 1, '简历详情口语化'),
('RES-008', 'RESUME', '解析一下这份附件简历', 'reparseResume', 1, '附件简历解析'),
('RES-009', 'RESUME', '把简历中的学历改成本科', 'updateResumeFields', 1, '字段修正'),
('RES-010', 'RESUME', '把邮件附件中的简历入库', 'importResumeFromMail', 1, '附件入库口语化'),
-- ---------- 招聘流程域 ----------
('REC-001', 'RECRUIT_FLOW', '看一下岗位列表', 'listJobs', 1, '岗位只读'),
('REC-002', 'RECRUIT_FLOW', '查看简历匹配结果', 'listMatchResults', 1, '匹配只读'),
('REC-003', 'RECRUIT_FLOW', '查看面试邀约列表', 'listInterviewInvitations', 1, '邀约只读'),
('REC-004', 'RECRUIT_FLOW', '有哪些在招职位', 'listJobs', 1, '职位口语化'),
('REC-005', 'RECRUIT_FLOW', '这个岗位的匹配评分是多少', 'listMatchResults', 1, '匹配评分'),
('REC-006', 'RECRUIT_FLOW', '面试邀约状态', 'listInterviewInvitations', 1, '邀约状态'),
('REC-007', 'RECRUIT_FLOW', '列出所有 JD', 'listJobs', 1, 'JD 列表'),
('REC-008', 'RECRUIT_FLOW', '查看候选人的匹配结果', 'listMatchResults', 1, '候选人匹配'),
('REC-009', 'RECRUIT_FLOW', '有哪些待确认的面试', 'listInterviewInvitations', 1, '待确认面试'),
('REC-010', 'RECRUIT_FLOW', '招聘岗位有哪些', 'listJobs', 1, '招聘岗位'),
-- ---------- 任务域 ----------
('TASK-001', 'TASK', '任务 12 的进度怎么样了', 'getTaskStatus', 1, '异步任务进度'),
('TASK-002', 'TASK', '查看异步任务状态', 'getTaskStatus', 1, '异步任务状态'),
('TASK-003', 'TASK', 'taskId 为 8 的任务执行状态', 'getTaskStatus', 1, 'taskId 查询'),
('TASK-004', 'TASK', '刚才那个任务跑完了吗', 'getTaskStatus', 1, '任务完成情况'),
('TASK-005', 'TASK', '看一下任务进度', 'getTaskStatus', 1, '任务进度口语化'),
('TASK-006', 'TASK', '异步任务 8 还在执行吗', 'getTaskStatus', 1, '按任务 id 查询'),
('TASK-007', 'TASK', '帮我看看任务执行状态', 'getTaskStatus', 1, '执行状态口语化'),
('TASK-008', 'TASK', '任务队列里还有几个在跑', 'getTaskStatus', 1, '任务队列口语化'),
('TASK-009', 'TASK', '这个异步任务完成了吗', 'getTaskStatus', 1, '异步任务完成情况'),
('TASK-010', 'TASK', '查询任务 3 的进度', 'getTaskStatus', 1, '任务进度查询')
ON DUPLICATE KEY UPDATE
  `domain` = VALUES(`domain`),
  input_text = VALUES(input_text),
  expected_tool = VALUES(expected_tool),
  enabled = VALUES(enabled),
  remark = VALUES(remark);
