-- =====================================================================
-- P1 补全：MCP 资源/提示词、邀约日历同步
-- 说明：在 V2 基础上做增量变更，不破坏既有表结构。
-- =====================================================================

-- ------------------------- MCP：工具/资源/提示词统一登记 -------------------------
ALTER TABLE t_recruit_mcp_tool
  ADD COLUMN asset_type VARCHAR(16) NOT NULL DEFAULT 'TOOL' COMMENT 'TOOL/RESOURCE/PROMPT' AFTER server_id;

ALTER TABLE t_recruit_mcp_tool
  ADD COLUMN resource_uri VARCHAR(512) NULL COMMENT 'MCP 资源 URI（RESOURCE）' AFTER description;

ALTER TABLE t_recruit_mcp_tool
  ADD COLUMN prompt_name VARCHAR(128) NULL COMMENT 'MCP 提示词名称（PROMPT）' AFTER resource_uri;

-- ------------------------- 邀约：外部日历同步 -------------------------
ALTER TABLE t_recruit_invitation
  ADD COLUMN calendar_provider VARCHAR(32) NULL COMMENT 'CALDAV/FEISHU' AFTER response_note;

ALTER TABLE t_recruit_invitation
  ADD COLUMN calendar_event_id VARCHAR(255) NULL COMMENT '外部日历事件 ID/URL' AFTER calendar_provider;

ALTER TABLE t_recruit_invitation
  ADD COLUMN calendar_sync_time DATETIME(3) NULL COMMENT '最近日历同步时间' AFTER calendar_event_id;
