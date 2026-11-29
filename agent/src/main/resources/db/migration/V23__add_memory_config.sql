-- ============================================================================
-- V23: Agent 记忆全局配置表（单行）
-- 说明：记忆容量 / 过期时间 / 检索阈值等参数从 yml 迁到数据库，支持 ROOT 运行时修改，
--       修改后立即生效（服务端持有内存快照，更新时刷新）。
-- 表固定只有 id=1 一行，避免出现"多套配置不知道用哪套"的问题。
-- 依赖：V12（agent_memory）
-- ============================================================================
CREATE TABLE IF NOT EXISTS memory_config (
    id                     BIGINT       NOT NULL COMMENT '固定为 1',
    enabled                TINYINT      NOT NULL DEFAULT 1  COMMENT '记忆功能总开关：1 开 0 关',
    short_term_rounds      INT          NOT NULL DEFAULT 20 COMMENT '每个会话保留最近多少轮短期对话',
    short_term_ttl_minutes INT          NOT NULL DEFAULT 180 COMMENT '短期记忆内存缓存空闲过期时间（分钟）',
    long_term_expire_days  INT          NOT NULL DEFAULT 90 COMMENT '非永久长期记忆未访问多少天自动清理',
    context_short_term_limit INT        NOT NULL DEFAULT 6  COMMENT '注入上下文时最多取几条短期对话',
    context_long_term_limit  INT        NOT NULL DEFAULT 8  COMMENT '注入上下文时最多取几条长期偏好',
    context_key_fact_limit   INT        NOT NULL DEFAULT 8  COMMENT '注入上下文时最多取几条关键信息',
    context_max_chars        INT        NOT NULL DEFAULT 2000 COMMENT '注入上下文的字符上限',
    retrieval_threshold      INT        NOT NULL DEFAULT 0  COMMENT '检索相关度阈值（0~100，0 表示不过滤）',
    max_cached_sessions      INT        NOT NULL DEFAULT 500 COMMENT '短期记忆内存缓存最多保留多少个会话',
    updated_by             BIGINT       NULL     COMMENT '最后修改人 user_id',
    update_time            DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后修改时间',
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'Agent 记忆全局配置（单行）';

-- 种子行：参数默认值与 application.yml 中 memory.* 保持一致，保证迁移前后行为不变
INSERT INTO memory_config (id) VALUES (1)
ON DUPLICATE KEY UPDATE id = VALUES(id);
