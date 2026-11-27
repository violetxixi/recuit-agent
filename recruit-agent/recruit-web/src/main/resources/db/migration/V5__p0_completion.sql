-- =====================================================================
-- P0 补全：审计哈希链、审计导出与告警、新增页面权限、沙箱执行工具
-- 说明：在 V4 基础上增量变更，不破坏既有表结构。
-- =====================================================================

-- ------------------------- 审计日志哈希链 -------------------------
ALTER TABLE t_recruit_audit_log
  ADD COLUMN prev_hash VARCHAR(64) NULL COMMENT '上一条审计记录哈希' AFTER trace_id,
  ADD COLUMN entry_hash VARCHAR(64) NULL COMMENT '当前记录哈希（含 prev_hash）' AFTER prev_hash;

ALTER TABLE t_recruit_audit_log
  ADD KEY idx_entry_hash (entry_hash);

-- ------------------------- 审计导出（含审批与 7 天过期） -------------------------
CREATE TABLE IF NOT EXISTS t_recruit_audit_export (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  requester_id BIGINT NOT NULL COMMENT '申请人',
  requester_name VARCHAR(64) NULL,
  reason VARCHAR(512) NOT NULL COMMENT '导出原因',
  filters_json JSON NULL COMMENT '导出筛选条件快照',
  file_name VARCHAR(255) NULL,
  storage_path VARCHAR(512) NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING_APPROVAL' COMMENT 'PENDING_APPROVAL/READY/REJECTED/EXPIRED',
  approver_id BIGINT NULL,
  approval_comment VARCHAR(512) NULL,
  approve_time DATETIME(3) NULL,
  expire_time DATETIME(3) NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_requester (requester_id, create_time),
  KEY idx_status (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计日志导出记录';

-- ------------------------- 审计告警 -------------------------
CREATE TABLE IF NOT EXISTS t_recruit_audit_alert (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  alert_type VARCHAR(32) NOT NULL COMMENT 'HIGH_RISK/DENIED/FAILED_BURST/EXPORT',
  level VARCHAR(16) NOT NULL DEFAULT 'WARN' COMMENT 'INFO/WARN/CRITICAL',
  event_type VARCHAR(64) NULL,
  object_type VARCHAR(64) NULL,
  object_id VARCHAR(64) NULL,
  message VARCHAR(512) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/HANDLED',
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_type (alert_type, create_time),
  KEY idx_status (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计告警';

-- ------------------------- 新增权限与菜单 -------------------------
INSERT INTO t_recruit_permission (id, perm_code, perm_name, perm_type, menu_id, parent_id, route_path, component, icon, order_num, status) VALUES
 (1300, 'recruit:menu:dashboard', '招聘工作台', 'MENU', 1005, 0, '/dashboard', 'Dashboard', 'Odometer', 0, 'ENABLED'),
 (1301, 'recruit:menu:jd',        'JD 与门槛',  'MENU', 1006, 0, '/jobs',      'Jobs',      'Postcard', 11, 'ENABLED'),
 (1302, 'recruit:menu:template',  '邀约模板',   'MENU', 1007, 0, '/templates', 'Templates', 'EditPen',  12, 'ENABLED'),
 (1303, 'recruit:menu:blacklist', '黑名单',     'MENU', 1008, 0, '/blacklist', 'Blacklist', 'CircleClose', 13, 'ENABLED'),
 (1304, 'recruit:menu:config',    '系统配置',   'MENU', 1009, 0, '/configs',   'Configs',   'Setting',  14, 'ENABLED')
ON DUPLICATE KEY UPDATE perm_name = VALUES(perm_name), route_path = VALUES(route_path);

INSERT INTO t_recruit_permission (id, perm_code, perm_name, perm_type, menu_id, parent_id, order_num, status) VALUES
 (1310, 'recruit:dashboard:view',  '查看工作台',     'BUTTON', 1005, 1005, 1, 'ENABLED'),
 (1320, 'recruit:audit:approve',   '审批审计导出',   'BUTTON', 1080, 1080, 11, 'ENABLED'),
 (1321, 'recruit:audit:alert:list','查看审计告警',   'BUTTON', 1080, 1080, 12, 'ENABLED'),
 (1322, 'recruit:audit:alert:handle','处理审计告警', 'BUTTON', 1080, 1080, 13, 'ENABLED')
ON DUPLICATE KEY UPDATE perm_name = VALUES(perm_name);

-- 系统管理员：全部权限
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 4, id FROM t_recruit_permission WHERE id BETWEEN 1300 AND 1399;

-- 招聘管理员
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 3, id FROM t_recruit_permission
WHERE perm_code IN ('recruit:menu:dashboard','recruit:menu:jd','recruit:menu:template',
                    'recruit:menu:blacklist','recruit:dashboard:view',
                    'recruit:audit:approve','recruit:audit:alert:list');

-- 招聘经理
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 2, id FROM t_recruit_permission
WHERE perm_code IN ('recruit:menu:dashboard','recruit:menu:jd','recruit:menu:blacklist',
                    'recruit:dashboard:view','recruit:audit:alert:list');

-- 招聘 HR 专员
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 1, id FROM t_recruit_permission
WHERE perm_code IN ('recruit:menu:dashboard','recruit:menu:jd','recruit:menu:blacklist',
                    'recruit:dashboard:view');

-- Agent 运维 / 审计员
INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 5, id FROM t_recruit_permission
WHERE perm_code IN ('recruit:menu:dashboard','recruit:dashboard:view',
                    'recruit:audit:alert:list','recruit:audit:alert:handle');

INSERT IGNORE INTO t_recruit_role_permission (role_id, permission_id)
SELECT 6, id FROM t_recruit_permission
WHERE perm_code IN ('recruit:menu:dashboard','recruit:dashboard:view',
                    'recruit:audit:alert:list');

-- ------------------------- 沙箱执行工具（L3，默认双人审批） -------------------------
INSERT INTO t_recruit_agent_tool
 (id, tool_code, tool_name, description, module, tool_type, risk_level, param_schema, required_permission,
  approval_policy, rate_limit_per_min, daily_quota, timeout_ms, idempotent, sandbox_policy, status, version, published_time)
VALUES
 (11, 'recruit.sandbox.exec', '沙箱命令执行', '在受限 Docker 容器中执行受控命令（禁用网络、只读根文件系统），仅运维排障使用。', 'agent', 'INTERNAL', 'L3',
  '{"type":"object","required":["command"],"properties":{"command":{"type":"array","items":{"type":"string"}},"image":{"type":"string"},"timeoutMs":{"type":"integer","maximum":60000}}}',
  'recruit:agent:invoke', 'DUAL', 3, 20, 60000, '0', '{"exec":true,"network":false,"readOnly":true}', 'PUBLISHED', 1, CURRENT_TIMESTAMP(3))
ON DUPLICATE KEY UPDATE tool_name = VALUES(tool_name), description = VALUES(description),
  risk_level = VALUES(risk_level), param_schema = VALUES(param_schema), approval_policy = VALUES(approval_policy),
  status = 'PUBLISHED';
