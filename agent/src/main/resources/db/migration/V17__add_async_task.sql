-- V16: 统一异步任务（长耗时任务"提交-查询状态"模式）
-- 适用：邮件同步、简历重新解析、批量匹配
-- 状态枚举：PENDING / RUNNING / SUCCESS / FAILED / CANCELLED

CREATE TABLE IF NOT EXISTS async_task (
  id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '任务 id',
  user_id       BIGINT       NOT NULL COMMENT '发起用户',
  task_type     VARCHAR(32)  NOT NULL COMMENT '任务类型：MAIL_SYNC / RESUME_REPARSE / MATCH_RUN',
  biz_id        BIGINT       NULL COMMENT '业务 id（mailboxId / resumeId / jdId）',
  title         VARCHAR(128) NULL COMMENT '任务标题（展示用）',
  status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT '状态枚举',
  progress      INT          NOT NULL DEFAULT 0 COMMENT '进度 0-100',
  message       VARCHAR(512) NULL COMMENT '状态说明',
  result_json   LONGTEXT     NULL COMMENT '成功结果（JSON）',
  error_message VARCHAR(1024) NULL COMMENT '失败原因',
  create_time   DATETIME     NOT NULL,
  update_time   DATETIME     NOT NULL,
  finish_time   DATETIME     NULL,
  PRIMARY KEY (id),
  KEY idx_async_task_user (user_id, create_time),
  KEY idx_async_task_user_type (user_id, task_type, create_time),
  KEY idx_async_task_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='异步任务';

-- 工具目录：任务状态查询（基础通用工具）
INSERT INTO tool_category (parent_id, code, name, sort, description) VALUES
  (NULL, 'TASK', '任务管理', 40, '长耗时任务的提交与状态查询')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  sort = VALUES(sort),
  description = VALUES(description);

INSERT INTO agent_tool (tool_code, tool_name, category_id, description, enabled, sort) VALUES
  ('getTaskStatus', '查询任务状态',
   (SELECT id FROM tool_category WHERE code = 'TASK' LIMIT 1),
   '查询邮件同步/简历重解析/批量匹配等异步任务的进度、结果与失败原因', 1, 1)
ON DUPLICATE KEY UPDATE
  tool_name = VALUES(tool_name),
  category_id = VALUES(category_id),
  description = VALUES(description),
  enabled = VALUES(enabled),
  sort = VALUES(sort);
