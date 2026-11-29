-- ============================================================================
-- V24: 个人工具扩展（HTTP API / MCP / 自定义函数）
-- 说明：
--   1) personal_tool          用户自建工具定义（三类工具共用一张表，tool_type 区分）
--   2) personal_mcp_server    用户配置的 MCP 服务器（仅 Streamable HTTP）
--   3) personal_mcp_tool      MCP 服务器上自动发现的工具快照
--   4) personal_tool_call_log 个人工具调用日志（异步写入，便于追溯与排障）
-- 权限：全部按 user_id 严格隔离（ROOT 也不可越权访问他人个人工具）。
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 个人工具定义
-- param_schema：JSON 数组，元素为 {name,type,required,description,defaultValue}
-- config_json ：按 tool_type 存不同结构（HTTP / MCP / FUNCTION）
-- secret_cipher：AES/GCM 加密后的凭据（API Key / Bearer Token / client_secret）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS personal_tool (
    id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id           BIGINT       NOT NULL COMMENT '所属用户 id',
    tool_code         VARCHAR(64)  NOT NULL COMMENT '工具编码（Agent 调用名，小写字母/数字/下划线）',
    tool_name         VARCHAR(100) NOT NULL COMMENT '工具名称（展示用）',
    tool_type         VARCHAR(16)  NOT NULL COMMENT '工具类型：HTTP / MCP / FUNCTION',
    description       VARCHAR(500) NULL     COMMENT '工具描述（下发给模型）',
    param_schema      TEXT         NULL     COMMENT '参数定义 JSON 数组',
    config_json       TEXT         NULL     COMMENT '类型相关配置 JSON',
    secret_cipher     VARCHAR(2048) NULL    COMMENT '加密后的凭据（AES/GCM）',
    enabled           TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用：1 启用 0 停用',
    need_confirm      TINYINT      NOT NULL DEFAULT 0 COMMENT '是否写操作需用户确认：1 是 0 否',
    timeout_ms        INT          NOT NULL DEFAULT 15000 COMMENT '单次调用超时（毫秒）',
    call_count        BIGINT       NOT NULL DEFAULT 0 COMMENT '累计调用次数',
    last_call_time    DATETIME     NULL     COMMENT '最近一次调用时间',
    last_call_success TINYINT      NULL     COMMENT '最近一次调用是否成功：1 成功 0 失败',
    create_time       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_personal_tool_user_code (user_id, tool_code),
    KEY idx_personal_tool_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户个人工具定义';

-- ---------------------------------------------------------------------------
-- MCP 服务器连接配置
-- transport 当前仅支持 STREAMABLE_HTTP（预留字段便于后续扩展）
-- status：UNKNOWN 未连接 / CONNECTED 已连通 / ERROR 连接异常
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS personal_mcp_server (
    id                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id              BIGINT       NOT NULL COMMENT '所属用户 id',
    server_name          VARCHAR(100) NOT NULL COMMENT '服务器名称（用户自定义，唯一）',
    endpoint_url         VARCHAR(500) NOT NULL COMMENT 'MCP Streamable HTTP 端点',
    transport            VARCHAR(32)  NOT NULL DEFAULT 'STREAMABLE_HTTP' COMMENT '传输方式',
    auth_type            VARCHAR(16)  NOT NULL DEFAULT 'NONE' COMMENT '鉴权方式：NONE / BEARER / API_KEY',
    auth_header          VARCHAR(100) NULL     COMMENT 'API_KEY 模式下的请求头名（默认 X-API-Key）',
    secret_cipher        VARCHAR(2048) NULL    COMMENT '加密后的鉴权凭据',
    enabled              TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用：1 启用 0 停用',
    status               VARCHAR(16)  NOT NULL DEFAULT 'UNKNOWN' COMMENT '连接状态：UNKNOWN / CONNECTED / ERROR',
    remote_server_name   VARCHAR(200) NULL     COMMENT 'initialize 返回的服务器名称',
    remote_server_version VARCHAR(64) NULL     COMMENT 'initialize 返回的服务器版本',
    protocol_version     VARCHAR(32)  NULL     COMMENT '协商后的 MCP 协议版本',
    last_connect_time    DATETIME     NULL     COMMENT '最近一次连通时间',
    last_error           VARCHAR(500) NULL     COMMENT '最近一次连接错误',
    create_time          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_personal_mcp_server_user_name (user_id, server_name),
    KEY idx_personal_mcp_server_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户 MCP 服务器连接配置';

-- ---------------------------------------------------------------------------
-- MCP 工具快照（discover 时从 tools/list 同步）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS personal_mcp_tool (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id        BIGINT       NOT NULL COMMENT '所属用户 id（冗余存储便于隔离查询）',
    server_id      BIGINT       NOT NULL COMMENT '所属 MCP 服务器 id',
    name           VARCHAR(128) NOT NULL COMMENT '远端工具名',
    description    VARCHAR(500) NULL     COMMENT '远端工具描述',
    input_schema   TEXT         NULL     COMMENT '远端输入参数 JSON Schema',
    enabled        TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用该工具',
    last_sync_time DATETIME     NULL     COMMENT '最近一次同步时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_personal_mcp_tool_server_name (server_id, name),
    KEY idx_personal_mcp_tool_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'MCP 服务器工具快照';

-- ---------------------------------------------------------------------------
-- 个人工具调用日志
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS personal_tool_call_log (
    id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id          BIGINT        NOT NULL COMMENT '调用人 user_id',
    tool_id          BIGINT        NULL     COMMENT '个人工具 id',
    tool_code        VARCHAR(64)   NULL     COMMENT '工具编码',
    tool_type        VARCHAR(16)   NULL     COMMENT '工具类型：HTTP / MCP / FUNCTION',
    success          TINYINT       NOT NULL DEFAULT 0 COMMENT '是否成功：1 成功 0 失败',
    elapsed_ms       BIGINT        NOT NULL DEFAULT 0 COMMENT '耗时（毫秒）',
    request_summary  VARCHAR(1000) NULL     COMMENT '请求参数摘要（截断）',
    response_summary VARCHAR(1000) NULL     COMMENT '响应结果摘要（截断）',
    error_message    VARCHAR(1000) NULL     COMMENT '失败原因（截断）',
    session_id       BIGINT        NULL     COMMENT '关联会话 id（Agent 调用时）',
    create_time      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '调用时间',
    PRIMARY KEY (id),
    KEY idx_personal_tool_log_user_time (user_id, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '个人工具调用日志';
