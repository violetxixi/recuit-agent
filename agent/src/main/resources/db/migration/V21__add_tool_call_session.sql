-- ============================================================================
-- V21: 工具调用日志按会话归集（P2 执行轨迹）
-- 1) tool_call_log 增加 session_id：同一轮/同一会话的工具调用可在聊天页复盘；
-- 2) 增加 (session_id, create_time) 索引，支撑按会话正序拉取轨迹；
-- 3) 历史数据 session_id 为空，不回填，避免猜测归属。
-- ============================================================================

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tool_call_log' AND COLUMN_NAME = 'session_id');
SET @s := IF(@c = 0,
  'ALTER TABLE tool_call_log ADD COLUMN session_id BIGINT NULL COMMENT ''所属会话 id，用于聊天页执行轨迹'' AFTER user_id',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tool_call_log' AND INDEX_NAME = 'idx_tcl_session');
SET @s := IF(@c = 0,
  'ALTER TABLE tool_call_log ADD KEY idx_tcl_session (session_id, create_time)',
  'SELECT 1');
PREPARE stmt FROM @s; EXECUTE stmt; DEALLOCATE PREPARE stmt;
