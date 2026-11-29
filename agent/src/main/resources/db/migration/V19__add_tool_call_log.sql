-- ============================================================================
-- V18: 评测治理 —— 工具调用日志（评测样本 + 人工标注）
-- 1) tool_call_log：每次 Agent 工具调用一条记录（工具、用户、本轮输入、是否写操作、成功、耗时）；
-- 2) 标注字段：expected_tool / annotated / is_correct / annotate_time，
--    标注结果直接参与"工具选择准确率"与"写操作误触发率"统计；
-- 3) 索引按用户 + 时间、工具 + 时间、标注状态建立，支撑看板筛选。
-- 依赖：V5（agent_tool）；数据由 ToolCallLogService 异步写入，不做历史回填。
-- ============================================================================

CREATE TABLE IF NOT EXISTS tool_call_log (
  id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id        BIGINT       NULL COMMENT '调用用户（异步线程可能取不到，允许为空）',
  tool_code      VARCHAR(64)  NOT NULL COMMENT '工具编码（与 @Tool(name) 一致）',
  query_text     VARCHAR(500) NULL COMMENT '本轮用户输入（截断，供人工标注判断）',
  write_operation TINYINT     NOT NULL DEFAULT 0 COMMENT '1=写操作，0=只读',
  success        TINYINT      NOT NULL DEFAULT 1 COMMENT '1=成功，0=失败',
  elapsed_ms     BIGINT       NOT NULL DEFAULT 0 COMMENT '执行耗时（毫秒）',
  expected_tool  VARCHAR(64)  NULL COMMENT '人工标注的期望工具',
  annotated      TINYINT      NOT NULL DEFAULT 0 COMMENT '1=已标注，0=未标注',
  is_correct     TINYINT      NULL COMMENT '1=工具选择正确，0=错误；仅已标注时有值',
  annotate_time  DATETIME     NULL COMMENT '标注时间',
  create_time    DATETIME     NOT NULL COMMENT '调用时间',
  PRIMARY KEY (id),
  KEY idx_tcl_user_time (user_id, create_time),
  KEY idx_tcl_tool_time (tool_code, create_time),
  KEY idx_tcl_annotated (annotated, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'Agent 工具调用日志（评测样本）';
