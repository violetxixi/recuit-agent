-- ============================================================================
-- V11: AI 面试邀约
-- 1) interview_setting        每个用户的自动邀约开关与评分阈值
-- 2) interview_invitation     面试邀约主表（确认令牌 / 候选时间段 / 会议链接 / 状态流转）
-- 3) interview_reminder_task  候选人确认后生成的定时任务（面试开始前 10 分钟执行）
-- 4) interview_operation_log  全链路操作日志（创建/发送/确认/拒绝/建会/提醒/重试/失败/取消/过期）
-- 所有表以 user_id 作为数据隔离维度，ROOT 也不能跨用户访问
-- ============================================================================

CREATE TABLE IF NOT EXISTS interview_setting (
  id                  BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id             BIGINT   NOT NULL COMMENT '所属用户',
  auto_invite_enabled TINYINT  NOT NULL DEFAULT 1 COMMENT '是否开启自动邀约：1 开，0 关',
  score_threshold     INT      NOT NULL DEFAULT 85 COMMENT '自动邀约触发分数线（0-100）',
  create_time         DATETIME NOT NULL,
  update_time         DATETIME NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_interview_setting_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户面试邀约设置';

CREATE TABLE IF NOT EXISTS interview_invitation (
  id                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id            BIGINT       NOT NULL COMMENT '招聘方用户（数据隔离维度）',
  resume_id          BIGINT       NOT NULL COMMENT '候选人简历 id',
  jd_id              BIGINT       NOT NULL COMMENT '招聘岗位 id',
  match_id           BIGINT       NULL COMMENT '触发本次邀约的匹配结果 id',
  agent_model_id     BIGINT       NULL COMMENT 'Agent 判定所用模型 id（无可用模型时为空）',
  candidate_name     VARCHAR(64)  NULL COMMENT '候选人姓名',
  candidate_email    VARCHAR(128) NOT NULL COMMENT '候选人邮箱（取自简历）',
  interviewer_email  VARCHAR(128) NULL COMMENT '面试官邮箱（招聘方默认绑定邮箱）',
  score              DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT 'Agent 综合评分',
  status             VARCHAR(32)  NOT NULL DEFAULT 'PENDING_CONFIRM' COMMENT 'PENDING_CONFIRM/CONFIRMED/MEETING_CREATED/REJECTED/EXPIRED/CANCELLED/FAILED',
  token              VARCHAR(64)  NOT NULL COMMENT '邮件确认/拒绝链接中的一次性令牌',
  slots_json         TEXT         NOT NULL COMMENT '候选时间段 JSON 数组（slotId/start/end/label）',
  confirmed_slot     INT          NULL COMMENT '候选人选择的时间段下标（从 0 开始）',
  scheduled_start    DATETIME     NULL COMMENT '确认后的面试开始时间',
  scheduled_end      DATETIME     NULL COMMENT '确认后的面试结束时间',
  meeting_url        VARCHAR(512) NULL COMMENT '视频会议链接（邀约时预生成）',
  meeting_code       VARCHAR(128) NULL COMMENT '视频会议室编码',
  meeting_created_at DATETIME     NULL COMMENT '会议正式创建时间（面试开始前 10 分钟）',
  invite_sent_at     DATETIME     NULL COMMENT '最近一次邀约邮件发送成功时间',
  confirmed_at       DATETIME     NULL COMMENT '候选人确认时间',
  rejected_at        DATETIME     NULL COMMENT '候选人拒绝时间',
  cancelled_at       DATETIME     NULL COMMENT '招聘方取消时间',
  last_error         VARCHAR(512) NULL COMMENT '最近一次失败原因（成功时清空）',
  create_time        DATETIME     NOT NULL,
  update_time        DATETIME     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_invitation_resume_jd (resume_id, jd_id),
  UNIQUE KEY uk_invitation_token (token),
  KEY idx_invitation_owner (user_id, status, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 面试邀约';

CREATE TABLE IF NOT EXISTS interview_reminder_task (
  id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  invitation_id BIGINT       NOT NULL COMMENT '关联的面试邀约 id',
  user_id       BIGINT       NOT NULL COMMENT '招聘方用户（数据隔离维度）',
  status        VARCHAR(16)  NOT NULL DEFAULT 'WAITING' COMMENT 'WAITING/RUNNING/SUCCESS/FAILED/CANCELLED',
  execute_at    DATETIME     NOT NULL COMMENT '计划执行时间（面试开始前 10 分钟）',
  retry_count   INT          NOT NULL DEFAULT 0 COMMENT '已重试次数',
  last_error    VARCHAR(512) NULL COMMENT '最近一次失败原因',
  executed_at   DATETIME     NULL COMMENT '任务结束时间（成功/失败/取消）',
  create_time   DATETIME     NOT NULL,
  update_time   DATETIME     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_reminder_invitation (invitation_id),
  KEY idx_reminder_due (status, execute_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '面试会议创建/提醒定时任务';

CREATE TABLE IF NOT EXISTS interview_operation_log (
  id            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  invitation_id BIGINT        NOT NULL COMMENT '关联的面试邀约 id',
  user_id       BIGINT        NULL COMMENT '操作人用户 id（系统任务为空）',
  action        VARCHAR(32)   NOT NULL COMMENT 'INVITE_CREATED/INVITE_SENT/INVITE_RESENT/CONFIRMED/REJECTED/MEETING_CREATED/REMINDER_SENT/RETRY/FAILED/CANCELLED/EXPIRED',
  detail        VARCHAR(1000) NULL COMMENT '操作详情',
  create_time   DATETIME      NOT NULL,
  PRIMARY KEY (id),
  KEY idx_interview_log (invitation_id, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 面试邀约操作日志';
