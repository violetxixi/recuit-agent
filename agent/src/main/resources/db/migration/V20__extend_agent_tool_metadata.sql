-- ============================================================================
-- V20: Agent 工具治理元数据
-- 1) agent_tool 增加 risk_level / write_operation / need_confirm / timeout_ms，
--    让"工具目录"从纯展示升级为可参与路由、启停、评测与后续确认卡片的数据源；
-- 2) 按工具编码回填默认值（读工具 L0，写工具 L1/L2），全部语句幂等；
-- 3) 代码侧唯一真源是 com.recruit.tool.support.AgentToolCatalog，
--    启动时 AgentToolMetadataChecker 会校验"注解 / 目录 / 数据库"三方一致。
-- 依赖：V5（agent_tool）、V13~V18（工具播种）。
-- ============================================================================

-- ---------- 1) 风险级别 ----------
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_tool' AND COLUMN_NAME = 'risk_level');
SET @s := IF(@c = 0,
  'ALTER TABLE agent_tool ADD COLUMN risk_level VARCHAR(8) NOT NULL DEFAULT ''L0'' COMMENT ''风险级别：L0只读/L1低风险写/L2需确认写'' AFTER enabled',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 2) 是否写操作 ----------
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_tool' AND COLUMN_NAME = 'write_operation');
SET @s := IF(@c = 0,
  'ALTER TABLE agent_tool ADD COLUMN write_operation TINYINT NOT NULL DEFAULT 0 COMMENT ''1=写操作，0=只读'' AFTER risk_level',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 3) 是否需要用户确认 ----------
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_tool' AND COLUMN_NAME = 'need_confirm');
SET @s := IF(@c = 0,
  'ALTER TABLE agent_tool ADD COLUMN need_confirm TINYINT NOT NULL DEFAULT 0 COMMENT ''1=调用前需用户确认'' AFTER write_operation',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 4) 默认超时 ----------
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_tool' AND COLUMN_NAME = 'timeout_ms');
SET @s := IF(@c = 0,
  'ALTER TABLE agent_tool ADD COLUMN timeout_ms INT NOT NULL DEFAULT 10000 COMMENT ''默认超时（毫秒）'' AFTER need_confirm',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 5) 只读工具：L0 / 10s ----------
UPDATE agent_tool
   SET risk_level = 'L0', write_operation = 0, need_confirm = 0, timeout_ms = 10000
 WHERE tool_code IN (
   'listMails', 'searchMails', 'getMailDetail',
   'listUserMailboxes', 'listMailboxMails', 'listMailClassifications',
   'getMailClassificationDetail', 'getMailClassifyStats',
   'listResumes', 'getResumeDetail',
   'listJobs', 'listMatchResults', 'listInterviewInvitations',
   'getTaskStatus'
 );

-- ---------- 6) 低风险写：标记已读/未读 ----------
UPDATE agent_tool
   SET risk_level = 'L1', write_operation = 1, need_confirm = 1, timeout_ms = 15000
 WHERE tool_code IN ('markMailRead', 'markMailUnread');

-- ---------- 7) 低风险写：立即分类 ----------
UPDATE agent_tool
   SET risk_level = 'L1', write_operation = 1, need_confirm = 1, timeout_ms = 30000
 WHERE tool_code = 'classifyMail';

-- ---------- 8) 异步写：重解析 / 附件入库 ----------
UPDATE agent_tool
   SET risk_level = 'L1', write_operation = 1, need_confirm = 1, timeout_ms = 120000
 WHERE tool_code IN ('reparseResume', 'importResumeFromMail');

-- ---------- 9) 需确认写：人工审核 / 修正简历字段 ----------
UPDATE agent_tool
   SET risk_level = 'L2', write_operation = 1, need_confirm = 1, timeout_ms = 15000
 WHERE tool_code IN ('reviewMailClassification', 'updateResumeFields');

-- ---------- 10) 委派工具：本身不直接写库，但子 Agent 可能执行写操作，按 L1 管控 ----------
UPDATE agent_tool
   SET risk_level = 'L1', write_operation = 0, need_confirm = 0, timeout_ms = 120000
 WHERE tool_code IN ('askMailAgent', 'askClassifyAgent', 'askResumeAgent', 'askRecruitFlowAgent');
