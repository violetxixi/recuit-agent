-- ============================================================================
-- V27: AI 面试官（候选人在线多轮文本面试）
-- 1) ai_interview     面试场次：由面试邀约发起，快照简历/岗位正文，记录状态、进度与评分报告
-- 2) ai_interview_qa  逐轮问答：每场次固定题数，一问一答，唯一约束防止同一轮重复写入
-- 候选人通过 token 免登录访问，token 全局唯一；所有管理操作以 user_id 作为数据隔离维度
-- ============================================================================

CREATE TABLE IF NOT EXISTS ai_interview (
  id                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id            BIGINT       NOT NULL COMMENT '招聘方用户（数据隔离维度）',
  invitation_id      BIGINT       NOT NULL COMMENT '来源面试邀约 id（一份邀约对应一场 AI 面试）',
  resume_id          BIGINT       NULL COMMENT '候选人简历 id（快照来源，可为空）',
  jd_id              BIGINT       NULL COMMENT '招聘岗位 id（快照来源，可为空）',
  jd_title           VARCHAR(128) NULL COMMENT '岗位名称（冗余，候选人页面展示）',
  candidate_name     VARCHAR(64)  NULL COMMENT '候选人姓名（冗余，候选人页面展示）',
  candidate_email    VARCHAR(128) NULL COMMENT '候选人邮箱（冗余，仅供招聘方查看）',
  token              VARCHAR(64)  NOT NULL COMMENT '候选人免登录访问令牌',
  status             VARCHAR(16)  NOT NULL DEFAULT 'CREATED' COMMENT 'CREATED/IN_PROGRESS/COMPLETED/CANCELLED/EXPIRED',
  total_rounds       INT          NOT NULL DEFAULT 6 COMMENT '固定提问轮数（达到后自动结束）',
  answered_rounds    INT          NOT NULL DEFAULT 0 COMMENT '已完成作答的轮数',
  current_round      INT          NOT NULL DEFAULT 0 COMMENT '当前进行到第几轮（0 表示尚未开始）',
  resume_text        LONGTEXT     NULL COMMENT '创建时的简历正文快照（用于出题与评分）',
  jd_text            LONGTEXT     NULL COMMENT '创建时的岗位正文快照（用于出题与评分）',
  started_at         DATETIME     NULL COMMENT '候选人开始面试时间',
  finished_at        DATETIME     NULL COMMENT '面试结束（评分完成）时间',
  expire_at          DATETIME     NULL COMMENT '候选人链接失效时间',
  score              DECIMAL(5,1) NULL COMMENT '综合得分（四维之和，0-100）',
  technical_score    INT          NULL COMMENT '专业能力（0-25）',
  project_score      INT          NULL COMMENT '项目经验（0-25）',
  communication_score INT         NULL COMMENT '沟通表达（0-25）',
  fit_score          INT          NULL COMMENT '岗位匹配（0-25）',
  summary            TEXT         NULL COMMENT '总体评价摘要',
  strengths          TEXT         NULL COMMENT '候选人优点',
  risks              TEXT         NULL COMMENT '风险与不足',
  suggestion         TEXT         NULL COMMENT '后续建议',
  create_time        DATETIME     NOT NULL,
  update_time        DATETIME     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ai_interview_invitation (invitation_id),
  UNIQUE KEY uk_ai_interview_token (token),
  KEY idx_ai_interview_owner (user_id, create_time),
  KEY idx_ai_interview_expire (status, expire_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 面试场次';

CREATE TABLE IF NOT EXISTS ai_interview_qa (
  id           BIGINT     NOT NULL AUTO_INCREMENT COMMENT '主键',
  interview_id BIGINT     NOT NULL COMMENT '所属 AI 面试场次 id',
  round_no     INT        NOT NULL COMMENT '轮次（从 1 开始）',
  question     TEXT       NOT NULL COMMENT 'AI 面试官提出的问题',
  answer       MEDIUMTEXT NULL COMMENT '候选人回答（未作答时为空）',
  asked_at     DATETIME   NULL COMMENT '提问时间',
  answered_at  DATETIME   NULL COMMENT '作答时间',
  create_time  DATETIME   NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ai_qa_round (interview_id, round_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 面试逐轮问答';
