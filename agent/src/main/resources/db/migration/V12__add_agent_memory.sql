-- ============================================================================
-- V12: Agent 分层记忆管理
-- 单表 agent_memory 承载三层记忆，按 memory_type 区分：
--   SHORT_TERM  短期对话上下文记忆（每轮对话一条，按会话保留最近 N 轮）
--   LONG_TERM   长期用户偏好记忆（偏好/习惯/要求，非永久记忆 90 天未访问自动清理）
--   KEY_FACT    关键信息提取记忆（姓名/邮箱/手机号/岗位/公司等实体事实）
-- 所有数据以 user_id 隔离；permanent=1 表示用户标记为永久保留，不参与过期清理。
-- ============================================================================

CREATE TABLE IF NOT EXISTS agent_memory (
  id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id          BIGINT        NOT NULL COMMENT '所属用户（数据隔离维度）',
  session_id       BIGINT        NULL COMMENT '关联会话；短期记忆按会话组织，长期/关键信息可为空',
  memory_type      VARCHAR(16)   NOT NULL COMMENT 'SHORT_TERM/LONG_TERM/KEY_FACT',
  content          VARCHAR(1000) NOT NULL COMMENT '记忆内容（对话轮次/偏好句子/事实条目）',
  keywords         VARCHAR(512)  NULL COMMENT '关键词，逗号分隔，用于检索匹配',
  importance       TINYINT       NOT NULL DEFAULT 2 COMMENT '重要度 1-5，数值越大越优先注入',
  permanent        TINYINT       NOT NULL DEFAULT 0 COMMENT '是否永久保留：1 是，0 否（不参与过期清理）',
  access_count     INT           NOT NULL DEFAULT 0 COMMENT '被检索注入的次数',
  last_access_time DATETIME      NULL COMMENT '最近一次被检索/访问时间，90 天未访问据此判断',
  expire_time      DATETIME      NULL COMMENT '过期时间：非永久长期记忆 = 最近访问 + 90 天，永久记忆为空',
  create_time      DATETIME      NOT NULL,
  update_time      DATETIME      NOT NULL,
  PRIMARY KEY (id),
  KEY idx_memory_owner_type (user_id, memory_type, update_time),
  KEY idx_memory_session (user_id, session_id, create_time),
  KEY idx_memory_expire (memory_type, permanent, expire_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'Agent 分层记忆（短期/长期偏好/关键信息）';
